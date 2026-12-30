package io.github.abdullahamr871.neuropad.ui

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as SystemSettings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.abdullahamr871.neuropad.adb.AdbConnectionManager
import io.github.abdullahamr871.neuropad.adb.AdbDiscovery
import io.github.abdullahamr871.neuropad.adb.AdbPairingService
import io.github.abdullahamr871.neuropad.adb.AdbPortFinder
import io.github.abdullahamr871.neuropad.adb.PhoneVirtualPcHost
import io.github.abdullahamr871.neuropad.adb.VirtualPc
import io.github.abdullahamr871.neuropad.bridge.AccessMode
import io.github.abdullahamr871.neuropad.bridge.AdbStatus
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import io.github.abdullahamr871.neuropad.bridge.GamepadBridgeService
import io.github.abdullahamr871.neuropad.bridge.Settings
import io.github.abdullahamr871.neuropad.bridge.Shell
import io.github.abdullahamr871.neuropad.core.Buttons
import io.github.abdullahamr871.neuropad.core.EmulationProfile
import io.github.abdullahamr871.neuropad.core.LayoutMode
import io.github.abdullahamr871.neuropad.haptics.Check
import io.github.abdullahamr871.neuropad.haptics.Diagnostics
import io.github.abdullahamr871.neuropad.haptics.PhoneRumble
import io.github.abdullahamr871.neuropad.adb.RemoteAdbSetup
import io.github.abdullahamr871.neuropad.input.InputGamepads
import io.github.abdullahamr871.neuropad.usb.UsbGamepadManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** UI state and actions. Everything that touches ADB, root or files runs on Dispatchers.IO. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val context get() = getApplication<Application>()
    val settings = Settings(app)

    var profile by mutableStateOf(settings.profile); private set
    var layoutMode by mutableStateOf(settings.layoutMode); private set
    var accessMode by mutableStateOf(settings.accessMode); private set
    var hotspotOffline by mutableStateOf(settings.hotspotOffline); private set
    var customMapping by mutableStateOf(settings.customMapping()); private set
    var rumbleGain by mutableFloatStateOf(settings.rumbleGain); private set
    var rumbleTimeoutMs by mutableIntStateOf(settings.rumbleTimeoutMs); private set
    var phoneFallback by mutableStateOf(settings.phoneVibrationFallback); private set
    var lowThreshold by mutableIntStateOf(settings.hapticLowThreshold); private set
    var highThreshold by mutableIntStateOf(settings.hapticHighThreshold); private set
    var smoothing by mutableStateOf(settings.hapticSmoothing); private set
    var homeCombo by mutableStateOf(settings.homeCombo); private set
    var autoStart by mutableStateOf(settings.autoStart); private set
    var minPulseMs by mutableIntStateOf(settings.minPulseMs); private set
    var muteSystemHaptics by mutableStateOf(settings.muteSystemHaptics); private set
    var phoneRumble by mutableStateOf(settings.phoneRumble); private set
    var paired by mutableStateOf(settings.paired); private set

    /** True when this device has a Wi-Fi network; Wireless debugging switches itself off without one. */
    var onWifi by mutableStateOf(true); private set

    /** Without USB debugging, Android stops ADB, and with it port 5555, as soon as Wireless debugging ends. */
    var usbDebugging by mutableStateOf(isUsbDebuggingOn()); private set
    var wirelessDebugging by mutableStateOf(isWirelessDebuggingOn()); private set
    var port5555Open by mutableStateOf(false); private set

    val virtualPcNeed: VirtualPc.Need get() = VirtualPc.need(usbDebugging, onWifi, wirelessDebugging, port5555Open)

    /** The switches can also change while the app stays open, from quick settings or split screen. */
    private val debuggingObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = refreshPhoneState()
    }

    private val wifiObserver = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = changed()
        override fun onLost(network: Network) = changed()
        private fun changed() {
            viewModelScope.launch { refreshPhoneState() }
        }
    }

    init {
        try {
            context.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), wifiObserver,
            )
        } catch (_: Exception) {
            // Still refreshed whenever the app is opened.
        }
        for (key in listOf(SystemSettings.Global.ADB_ENABLED, WIRELESS_DEBUGGING_KEY)) {
            context.contentResolver.registerContentObserver(SystemSettings.Global.getUriFor(key), false, debuggingObserver)
        }
    }

    private fun refreshPhoneState() {
        onWifi = hasWifi()
        usbDebugging = isUsbDebuggingOn()
        wirelessDebugging = isWirelessDebuggingOn()
        if (accessMode == AccessMode.PORT_5555) {
            viewModelScope.launch { port5555Open = withContext(Dispatchers.IO) { PhoneVirtualPcHost.portAnswers() } }
        }
    }

    /** Android TV / Google TV: no notifications to type a pairing code into. */
    val isTv: Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    /** The Virtual PC needs Wireless debugging (Android 11), and a TV cannot show its pairing steps. */
    val hasVirtualPc: Boolean = !isTv && Build.VERSION.SDK_INT >= 30

    /** Progress or result of setting up another device (a TV) from this phone. */
    var tvSetupMessage by mutableStateOf<String?>(null); private set

    /** Name of a compatible pad that is plugged in (whether or not the bridge runs). */
    var detectedPad by mutableStateOf<String?>(null); private set
    /** Text of a blocking progress dialog, or null. */
    var busy by mutableStateOf<String?>(null); private set
    /** Virtual button currently waiting for a physical press in the mapping editor. */
    var captureTarget by mutableStateOf<Int?>(null)
    var checks by mutableStateOf<List<Check>>(emptyList()); private set
    var report by mutableStateOf<String?>(null)
    var batteryExempt by mutableStateOf(true); private set

    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** Emits the index of the tab the UI should switch to. */
    val navigate = MutableSharedFlow<Int>(extraBufferCapacity = 2)

    private var discovery: AdbDiscovery? = null

    private fun say(text: String) {
        messages.tryEmit(text)
    }

    // ---- Lifecycle -----------------------------------------------------------------------

    fun onResume() {
        refreshUsb()
        refreshPhoneState()
        paired = settings.paired
        val pm = context.getSystemService(PowerManager::class.java)
        batteryExempt = Build.VERSION.SDK_INT < 23 || pm.isIgnoringBatteryOptimizations(context.packageName)
        viewModelScope.launch(Dispatchers.IO) {
            // Reflect a connection that already exists (service, pairing notification, ...).
            if (accessMode != AccessMode.ROOT) {
                val connected = try {
                    AdbConnectionManager.get(context).isConnected
                } catch (_: Throwable) {
                    false
                }
                if (connected && BridgeState.adb.value !is AdbStatus.Connected) {
                    BridgeState.adb.value = AdbStatus.Connected(settings.adbPort)
                } else if (!connected && BridgeState.adb.value is AdbStatus.Connected) {
                    BridgeState.adb.value = AdbStatus.Disconnected
                }
                // Back from Developer options after pairing: connect without waiting for mDNS,
                // which can take a while to announce the port again (or never, on some phones).
                val idle = BridgeState.adb.value.let { it is AdbStatus.Disconnected || it is AdbStatus.Failed }
                if (!connected && idle && accessMode == AccessMode.WIRELESS_DEBUGGING &&
                    settings.paired && settings.wirelessPort > 0
                ) {
                    withContext(Dispatchers.Main) { connectAdb(settings.wirelessPort, quiet = true) }
                }
                // The port outlives the app and needs no Wi-Fi, so pick it up again without asking.
                if (!connected && idle && accessMode == AccessMode.PORT_5555 && settings.port5555Accepted &&
                    !VirtualPc.state.value.running && PhoneVirtualPcHost.portAnswers()
                ) {
                    withContext(Dispatchers.Main) { connectAdb(quiet = true) }
                }
            }
            refreshChecksBlocking()
        }
        if (accessMode == AccessMode.WIRELESS_DEBUGGING) startDiscovery()
    }

    fun onPause() = stopDiscovery()

    /** A gamepad was just plugged in (the system opened or notified the app). */
    fun onGamepadAttached() {
        refreshUsb()
        if (autoStart && detectedPad != null && !BridgeState.status.value.isActive) toggleBridge()
    }

    fun refreshUsb() {
        detectedPad = BridgeState.usbDeviceName.value
            ?: UsbGamepadManager.findCompatible(context)?.let(UsbGamepadManager::displayName)
            ?: InputGamepads.first(context)?.name
    }

    private fun startDiscovery() {
        if (Build.VERSION.SDK_INT < 30) return // Wireless debugging exists from Android 11
        if (discovery == null) {
            discovery = AdbDiscovery(context, object : AdbDiscovery.Listener {
                override fun onConnectPort(port: Int) {
                    if (settings.accessMode != AccessMode.WIRELESS_DEBUGGING) return
                    settings.wirelessPort = port
                    val idle = BridgeState.adb.value.let { it is AdbStatus.Disconnected || it is AdbStatus.Failed }
                    if (idle && settings.paired) connectAdb(port, quiet = true)
                }
            })
        }
        discovery?.start()
    }

    private fun stopDiscovery() {
        discovery?.stop()
    }

    // ---- Bridge --------------------------------------------------------------------------

    fun toggleBridge() {
        if (BridgeState.status.value.isActive) {
            GamepadBridgeService.stop(context)
            return
        }
        refreshUsb()
        if (detectedPad == null) {
            say("Connect your gamepad first, with a USB cable or over Bluetooth. The bridge only runs while one is connected.")
            return
        }
        val adbConnected = BridgeState.adb.value is AdbStatus.Connected
        if (accessMode == AccessMode.WIRELESS_DEBUGGING && !adbConnected && settings.wirelessPort == 0) {
            say(if (settings.paired) "Turn on Wireless debugging, then tap Connect." else "Pair with Wireless debugging first.")
            navigate.tryEmit(TAB_CONNECTION)
            return
        }
        GamepadBridgeService.start(context)
    }

    fun selectProfile(value: EmulationProfile) {
        if (value == profile) return
        profile = value
        settings.profile = value
        if (GamepadBridgeService.isRunning) {
            say("Restarting the bridge as ${value.shortLabel}")
            GamepadBridgeService.restart(context)
        }
    }

    fun selectLayout(value: LayoutMode) {
        layoutMode = value
        settings.layoutMode = value
        GamepadBridgeService.reload(context)
    }

    fun mapButton(physical: Int, virtual: Int) {
        settings.setCustomMapping(physical, virtual)
        customMapping = settings.customMapping()
        captureTarget = null
        val names = profile.buttonNames
        say(
            "Physical ${Buttons.XBOX_NAMES[physical]} now presses ${names[virtual]}" +
                if (layoutMode != LayoutMode.CUSTOM) ". Select the Custom layout to use it." else "",
        )
        GamepadBridgeService.reload(context)
    }

    fun resetMapping() {
        settings.resetCustomMapping()
        customMapping = settings.customMapping()
        GamepadBridgeService.reload(context)
        say("Mapping reset")
    }

    fun testRumble(left: Int, right: Int) {
        if (!GamepadBridgeService.isRunning || BridgeState.usbDeviceName.value == null) {
            say("Start the bridge with the gamepad connected to test rumble.")
            return
        }
        GamepadBridgeService.testRumble(context, left, right)
    }

    // ---- Haptic settings -----------------------------------------------------------------

    fun updateGain(value: Float) { rumbleGain = value; settings.rumbleGain = value; GamepadBridgeService.reload(context) }
    fun updateTimeout(value: Int) { rumbleTimeoutMs = value; settings.rumbleTimeoutMs = value; GamepadBridgeService.reload(context) }
    fun updateLow(value: Int) { lowThreshold = value; settings.hapticLowThreshold = value; GamepadBridgeService.reload(context) }
    fun updateHigh(value: Int) { highThreshold = value; settings.hapticHighThreshold = value; GamepadBridgeService.reload(context) }
    fun updateSmoothing(value: Boolean) { smoothing = value; settings.hapticSmoothing = value; GamepadBridgeService.reload(context) }
    fun updateHomeCombo(value: Boolean) { homeCombo = value; settings.homeCombo = value; GamepadBridgeService.reload(context) }
    fun updateMinPulse(value: Int) { minPulseMs = value; settings.minPulseMs = value; GamepadBridgeService.reload(context) }
    fun updateMuteSystem(value: Boolean) { muteSystemHaptics = value; settings.muteSystemHaptics = value; GamepadBridgeService.reload(context) }
    fun updatePhoneRumble(value: Boolean) {
        phoneRumble = value
        settings.phoneRumble = value
        GamepadBridgeService.reload(context)
        if (value && PhoneRumble.inputDevicesTakeVibration(context)) {
            say("Turn off \"Vibrate input devices\" in Developer options, otherwise Android sends this vibration to the controller.")
        }
    }
    fun updateAutoStart(value: Boolean) { autoStart = value; settings.autoStart = value }
    fun updateFallback(value: Boolean) {
        phoneFallback = value
        settings.phoneVibrationFallback = value
        if (GamepadBridgeService.isRunning) say("Applies the next time the bridge starts.")
    }

    // ---- Shell access --------------------------------------------------------------------

    fun selectAccessMode(mode: AccessMode) {
        if (mode == accessMode) return
        if (mode == AccessMode.ROOT) {
            busy = "Asking for root access"
            viewModelScope.launch {
                val ok = withContext(Dispatchers.IO) { Shell.hasRoot() }
                busy = null
                if (ok) {
                    applyAccessMode(mode)
                } else {
                    say("Root access was not granted. Is this phone rooted?")
                }
            }
        } else {
            applyAccessMode(mode)
        }
    }

    /** @return the job that drops the old connection. */
    private fun applyAccessMode(mode: AccessMode): Job {
        if (BridgeState.status.value.isActive) GamepadBridgeService.stop(context)
        if (mode != AccessMode.PORT_5555 && VirtualPc.state.value.running) stopVirtualPc()
        accessMode = mode
        settings.accessMode = mode
        if (mode != AccessMode.WIRELESS_DEBUGGING) {
            hotspotOffline = false
            settings.hotspotOffline = false
            stopDiscovery()
        } else {
            startDiscovery()
        }
        // The old connection belongs to the other mode's port.
        return viewModelScope.launch(Dispatchers.IO) {
            try {
                AdbConnectionManager.get(context).disconnect()
            } catch (_: Throwable) {
            }
            BridgeState.adb.value = AdbStatus.Disconnected
        }
    }

    fun updateHotspotOffline(value: Boolean) {
        hotspotOffline = value
        settings.hotspotOffline = value
    }

    /** @param port 0 = use the port that belongs to the current mode. */
    fun connectAdb(port: Int = 0, quiet: Boolean = false, thenStart: Boolean = false) {
        val target = if (port > 0) port else settings.adbPort
        if (target <= 0 && accessMode == AccessMode.WIRELESS_DEBUGGING && settings.paired) {
            findPortThenConnect(quiet, thenStart)
            return
        }
        if (target <= 0) {
            say("The port is not known yet. Open Wireless debugging in Developer options, or enter the port manually.")
            return
        }
        if (BridgeState.adb.value is AdbStatus.Connecting) return
        if (!quiet) busy = "Connecting to ADB on port $target"
        BridgeState.adb.value = AdbStatus.Connecting
        viewModelScope.launch {
            val error = withContext(Dispatchers.IO) {
                try {
                    val manager = AdbConnectionManager.get(context)
                    try {
                        manager.disconnect()
                    } catch (_: Throwable) {
                    }
                    if (manager.connect(AdbConnectionManager.LOOPBACK, target)) null else "connection refused"
                } catch (e: Throwable) {
                    when {
                        target != PhoneVirtualPcHost.PORT -> e.message ?: e.javaClass.simpleName
                        PhoneVirtualPcHost.portAnswers() ->
                            "Port 5555 is open, but the phone did not accept NeuroPad. If Android asks to allow debugging, tap Allow, then try again."
                        hasVirtualPc -> "Port 5555 is closed. Open it above, on this phone or with a computer."
                        else -> "Port 5555 is closed. Open it from a computer first."
                    }
                }
            }
            busy = null
            if (error == null) {
                if (accessMode == AccessMode.WIRELESS_DEBUGGING) settings.wirelessPort = target
                if (target == PhoneVirtualPcHost.PORT) settings.port5555Accepted = true
                BridgeState.adb.value = AdbStatus.Connected(target)
                if (!quiet) say("ADB connected")
                if (thenStart) GamepadBridgeService.start(context)
            } else {
                BridgeState.adb.value = AdbStatus.Failed(error)
                // mDNS may have reported the current port while this attempt (on an older one)
                // was running; the discovery callback skips connecting while one is in progress.
                val fresh = settings.wirelessPort
                if (accessMode == AccessMode.WIRELESS_DEBUGGING && fresh > 0 && fresh != target) {
                    connectAdb(fresh, quiet, thenStart)
                    return@launch
                }
                if (!quiet) say("Could not connect: $error")
            }
        }
    }

    /** For phones that never announce the Wireless debugging port to apps. */
    private fun findPortThenConnect(quiet: Boolean, thenStart: Boolean) {
        if (!quiet) busy = "Looking for the Wireless debugging port"
        viewModelScope.launch {
            val port = withContext(Dispatchers.IO) { AdbPortFinder.find() }
            busy = null
            if (port > 0) {
                settings.wirelessPort = port
                connectAdb(port, quiet, thenStart)
            } else if (!quiet) {
                say("Wireless debugging was not found. Turn it on in Developer options, or enter the port manually.")
            }
        }
    }

    fun startNotificationPairing() {
        AdbPairingService.start(context)
        openDeveloperOptions()
    }

    private var virtualPc: Job? = null

    /** Opens port 5555 on this phone without a computer. [pairAgain] when the phone forgot NeuroPad. */
    fun startVirtualPc(pairAgain: Boolean = false, port: Int = 0) {
        if (virtualPc?.isActive == true) return
        usbDebugging = isUsbDebuggingOn()
        if (!usbDebugging) {
            say("Turn on USB debugging in Developer options first.")
            return
        }
        if (port > 0) settings.wirelessPort = port // checked before any search
        if (pairAgain) {
            settings.paired = false
            paired = false
        }
        // Opening the port restarts the phone's ADB service, which would cut a running bridge off.
        if (BridgeState.status.value.isActive) GamepadBridgeService.stop(context)
        val oldLinkClosed = applyAccessMode(AccessMode.PORT_5555)
        VirtualPc.state.value = VirtualPc.State(VirtualPc.Phase.STARTING)
        val host = PhoneVirtualPcHost(context) {
            viewModelScope.launch { startNotificationPairing() }
        }
        virtualPc = viewModelScope.launch(Dispatchers.IO) {
            oldLinkClosed.join()
            try {
                VirtualPc(host).run { VirtualPc.state.value = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                BridgeState.log("Port 5555", "Unexpected: $e")
                VirtualPc.state.value = VirtualPc.State(VirtualPc.Phase.FAILED, "Something went wrong: ${e.message ?: e.javaClass.simpleName}")
            }
            withContext(Dispatchers.Main) {
                paired = settings.paired
                refreshPhoneState()
                if (VirtualPc.state.value.phase == VirtualPc.Phase.DONE) say("Port 5555 is open")
            }
        }
    }

    fun stopVirtualPc() {
        virtualPc?.cancel()
        virtualPc = null
        AdbPairingService.cancel(context)
        VirtualPc.state.value = VirtualPc.State()
    }

    fun closePort5555() {
        if (BridgeState.status.value.isActive) GamepadBridgeService.stop(context)
        busy = "Closing port 5555"
        viewModelScope.launch {
            val error = withContext(Dispatchers.IO) { PhoneVirtualPcHost.closePort(context) }
            busy = null
            if (error == null) VirtualPc.state.value = VirtualPc.State()
            say(if (error == null) "Port 5555 is closed" else "Could not close port 5555: $error")
        }
    }

    private fun isUsbDebuggingOn(): Boolean = try {
        SystemSettings.Global.getInt(context.contentResolver, SystemSettings.Global.ADB_ENABLED, 0) == 1
    } catch (_: Exception) {
        true // unknown: do not warn
    }

    private fun isWirelessDebuggingOn(): Boolean = try {
        SystemSettings.Global.getInt(context.contentResolver, WIRELESS_DEBUGGING_KEY, 0) == 1
    } catch (_: Exception) {
        true // some phones may not let apps read it: do not stand in the way
    }

    private fun hasWifi(): Boolean = try {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
    } catch (_: Exception) {
        true // unknown: do not warn
    }

    /** Pairs with a TV's Wireless debugging from this phone and opens its port 5555. */
    fun setUpOtherDevice(host: String, pairingPort: Int, code: String, connectPort: Int) {
        busy = "Setting up the TV"
        tvSetupMessage = null
        viewModelScope.launch {
            val error = withContext(Dispatchers.IO) {
                RemoteAdbSetup.openPort5555(context, host, pairingPort, code, connectPort)
            }
            busy = null
            tvSetupMessage = error ?: "Done. On the TV, open NeuroPad, choose \"Port 5555\" and tap Connect. " +
                "Repeat this after every TV restart."
            say(if (error == null) "Port 5555 is open on the TV" else error)
        }
    }

    fun pairManually(port: Int, code: String) {
        busy = "Pairing"
        viewModelScope.launch {
            val error = withContext(Dispatchers.IO) {
                AdbPairingService.pairNow(context, port, code, settings.wirelessPort)
            }
            busy = null
            paired = settings.paired
            say(error ?: "Paired with Wireless debugging")
        }
    }

    fun openWifiSettings() = launchFirst("Connect to Wi-Fi in the system settings.", Intent(SystemSettings.ACTION_WIFI_SETTINGS))

    fun openDeveloperOptions() = launchFirst(
        "Open Developer options from the system settings.",
        Intent(SystemSettings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
    )

    /** Without notifications there is no box to type the pairing code into. */
    fun openNotificationSettings() {
        say("Allow notifications for NeuroPad: the pairing code is typed into one. Then start again.")
        val intent = if (Build.VERSION.SDK_INT >= 26) {
            Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        }
        launchFirst("Allow notifications for NeuroPad in the system settings.", intent)
    }

    fun openHotspotSettings() = launchFirst(
        "Enable the mobile hotspot from the system settings.",
        Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings"),
        Intent("android.settings.PORTABLE_HOTSPOT_SETTINGS"),
        Intent(SystemSettings.ACTION_WIRELESS_SETTINGS),
    )

    fun requestBatteryExemption() {
        if (Build.VERSION.SDK_INT < 23) return
        launchFirst(
            "Open the battery settings and allow NeuroPad to run unrestricted.",
            Intent(SystemSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")),
            Intent(SystemSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        )
    }

    fun openUrl(url: String) = launchFirst("No browser found.", Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    private fun launchFirst(failure: String, vararg intents: Intent) {
        for (intent in intents) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
            }
        }
        say(failure)
    }

    // ---- Sharing -------------------------------------------------------------------------

    /** Shares the script that re-opens ADB port 5555 from a Windows PC after a reboot. */
    fun shareActivatorScript() {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) {
                File(context.cacheDir, "shared").apply { mkdirs() }
                    .resolve("NeuroPad_Activate_Port_5555.bat").apply { writeText(ACTIVATOR_BAT) }
            }
            share(file, "application/octet-stream", "Share the PC activator script")
        }
    }

    fun refreshChecks() {
        viewModelScope.launch(Dispatchers.IO) { refreshChecksBlocking() }
    }

    private fun refreshChecksBlocking() {
        checks = try {
            Diagnostics.quickChecks(context)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun buildReport() {
        busy = "Collecting diagnostics"
        viewModelScope.launch {
            report = withContext(Dispatchers.IO) {
                try {
                    Diagnostics.buildReport(context)
                } catch (e: Throwable) {
                    "Could not build the report: ${e.message}"
                }
            }
            busy = null
        }
    }

    fun shareReport() {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) {
                File(context.cacheDir, "shared").apply { mkdirs() }
                    .resolve("neuropad_diagnostics.txt").apply { writeText(report ?: Diagnostics.buildReport(context)) }
            }
            share(file, "text/plain", "Share diagnostics")
        }
    }

    private fun share(file: File, mime: String, title: String) {
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).setType(mime)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, file.name)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            say("Could not share the file: ${e.message}")
        }
    }

    override fun onCleared() {
        context.contentResolver.unregisterContentObserver(debuggingObserver)
        try {
            context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(wifiObserver)
        } catch (_: Exception) {
        }
        stopDiscovery()
        super.onCleared()
    }

    companion object {
        private const val WIRELESS_DEBUGGING_KEY = "adb_wifi_enabled"
        const val TAB_HOME = 0
        const val TAB_CONTROLLER = 1
        const val TAB_CONNECTION = 2
        const val TAB_SETTINGS = 3
        const val TAB_SUPPORT = 4

        const val REPO_URL = "https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation"
        const val KOFI_URL = "https://ko-fi.com/abdullahamr871"
        const val PAYPAL_URL = "https://paypal.me/abdullahamr871"

        private val ACTIVATOR_BAT = """
            @echo off
            title NeuroPad - Port 5555 Activator
            echo =======================================================
            echo  NeuroPad - Port 5555 Activator
            echo =======================================================
            echo.
            echo  Connect the phone with a USB cable and allow USB debugging.
            echo.
            set "ADB=adb"
            if exist "%~dp0tools\adb.exe" set "ADB=%~dp0tools\adb.exe"
            if exist "%~dp0adb.exe" set "ADB=%~dp0adb.exe"
            "%ADB%" version >nul 2>&1
            if errorlevel 1 (
                echo  adb was not found. Put this file next to adb.exe, or use the
                echo  NeuroPad one-click installer from:
                echo  $REPO_URL/releases/latest
                echo.
                pause
                exit /b 1
            )
            "%ADB%" wait-for-device
            "%ADB%" tcpip 5555
            echo.
            echo  Done. Unplug the cable, open NeuroPad and tap Connect.
            echo.
            pause
        """.trimIndent().replace("\n", "\r\n")
    }
}
