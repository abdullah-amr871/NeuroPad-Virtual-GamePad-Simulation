package io.github.abdullahamr871.neuropad.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.Vibrator
import android.provider.Settings as SystemSettings
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.abdullahamr871.neuropad.BuildConfig
import io.github.abdullahamr871.neuropad.adb.AdbConnectionManager
import io.github.abdullahamr871.neuropad.adb.AdbDiscovery
import io.github.abdullahamr871.neuropad.adb.AdbPairingService
import io.github.abdullahamr871.neuropad.adb.AdbPortFinder
import io.github.abdullahamr871.neuropad.adb.PhoneVirtualPcHost
import io.github.abdullahamr871.neuropad.adb.RemoteAdbSetup
import io.github.abdullahamr871.neuropad.adb.VirtualPc
import io.github.abdullahamr871.neuropad.bridge.AccessMode
import io.github.abdullahamr871.neuropad.bridge.AdbStatus
import io.github.abdullahamr871.neuropad.bridge.BridgeState
import io.github.abdullahamr871.neuropad.bridge.BridgeStatus
import io.github.abdullahamr871.neuropad.bridge.GamepadBridgeService
import io.github.abdullahamr871.neuropad.bridge.Settings
import io.github.abdullahamr871.neuropad.bridge.Shell
import io.github.abdullahamr871.neuropad.core.Buttons
import io.github.abdullahamr871.neuropad.core.EmulationProfile
import io.github.abdullahamr871.neuropad.core.LayoutMode
import io.github.abdullahamr871.neuropad.haptics.Check
import io.github.abdullahamr871.neuropad.haptics.Diagnostics
import io.github.abdullahamr871.neuropad.haptics.PhoneRumble
import io.github.abdullahamr871.neuropad.input.InputGamepads
import io.github.abdullahamr871.neuropad.update.Updates
import io.github.abdullahamr871.neuropad.usb.UsbGamepadManager
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/** How the last question to GitHub went. */
enum class UpdateCheck { NONE, CHECKING, DONE, FAILED }

/** UI state and actions. Everything that touches ADB, root or files runs on Dispatchers.IO. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val context get() = getApplication<Application>()
    val settings = Settings(app)

    var profile by mutableStateOf(settings.profile); private set
    var profileChosen by mutableStateOf(settings.profileChosen); private set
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
    var swapMotors by mutableStateOf(settings.swapMotors); private set
    var paired by mutableStateOf(settings.paired); private set

    /** True when this device has a Wi-Fi network; Wireless debugging switches itself off without one. */
    var onWifi by mutableStateOf(true); private set

    /** Without USB debugging, Android stops ADB, and with it port 5555, as soon as Wireless debugging ends. */
    var usbDebugging by mutableStateOf(isUsbDebuggingOn()); private set
    var wirelessDebugging by mutableStateOf(isWirelessDebuggingOn()); private set
    var port5555Open by mutableStateOf(false); private set
    /** Some connection can be used, whichever option is selected. Assumed until the first check is done. */
    private var linkOpen by mutableStateOf(true)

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
        viewModelScope.launch(Dispatchers.IO) {
            port5555Open = PhoneVirtualPcHost.portAnswers()
            linkOpen = PhoneVirtualPcHost.openLinks(settings).isNotEmpty()
        }
    }

    /** Android TV / Google TV: no notifications to type a pairing code into. */
    /** TVs and TV boxes have no vibration motor of their own. */
    val canVibrate: Boolean = (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.hasVibrator() == true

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
    /** Asks before "Report an issue" opens the email app. */
    var reporting by mutableStateOf(false)
    var batteryExempt by mutableStateOf(true); private set

    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** The donation reminder, shown every time the app is opened. */
    var remind by mutableStateOf(true)
        private set

    /** Set when NeuroPad itself opened a settings page, a website or the share sheet. */
    private var wentToOtherScreen = false

    fun onForeground() {
        wentToOtherScreen = false
    }

    /**
     * Android keeps the app in memory after it is left, so the next opening is prepared here. Steps
     * of the setup (settings, the pairing code) and a dark screen are not a new opening.
     */
    fun onBackground(screenOn: Boolean) {
        if (screenOn && !wentToOtherScreen && !VirtualPc.state.value.running) remind = true
    }

    fun closeReminder() {
        remind = false
    }

    /** Emits the index of the tab the UI should switch to. */
    val navigate = MutableSharedFlow<Int>(extraBufferCapacity = 2)

    private var discovery: AdbDiscovery? = null

    private fun say(text: String) {
        messages.tryEmit(text)
    }

    // ---- Updates -------------------------------------------------------------------------

    var updatesOn by mutableStateOf(settings.updateNotice); private set
    var updateCheck by mutableStateOf(if (settings.updateCheckedAt > 0) UpdateCheck.DONE else UpdateCheck.NONE); private set
    private var latestVersion by mutableStateOf(settings.latestVersion)
    private var updateClosed by mutableStateOf(settings.updateClosed)
    private var lastTry = 0L

    /** A version newer than this one, or null. */
    val newVersion: String? get() = latestVersion?.takeIf { Updates.isNewer(it, BuildConfig.VERSION_NAME) }

    /** The same, unless its notice was closed or notices are off. */
    val updateNotice: String? get() = newVersion?.takeIf { updatesOn && it != updateClosed }

    /** Once a day, when the app is opened. Being offline is no problem worth a message. */
    fun lookForUpdate() {
        val sinceCheck = System.currentTimeMillis() - settings.updateCheckedAt
        val sinceTry = SystemClock.elapsedRealtime() - lastTry
        if (updatesOn && sinceCheck !in 0 until UPDATE_CHECK_MS && (lastTry == 0L || sinceTry > UPDATE_RETRY_MS)) checkForUpdate()
    }

    fun checkForUpdate() {
        if (updateCheck == UpdateCheck.CHECKING) return
        updateCheck = UpdateCheck.CHECKING
        lastTry = SystemClock.elapsedRealtime()
        viewModelScope.launch {
            try {
                val version = withContext(Dispatchers.IO) { Updates.latest() }
                settings.saveUpdateCheck(version, System.currentTimeMillis())
                latestVersion = version
                updateCheck = UpdateCheck.DONE
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                BridgeState.log("Update", "Could not ask GitHub: ${e.message ?: e.javaClass.simpleName}")
                updateCheck = UpdateCheck.FAILED
            }
        }
    }

    fun switchUpdates(value: Boolean) {
        updatesOn = value
        settings.updateNotice = value
    }

    fun closeUpdateNotice() {
        updateClosed = newVersion
        settings.updateClosed = updateClosed
    }

    /** Opens the release on GitHub, where the app and what is new in it are. */
    fun openUpdate() {
        val version = newVersion ?: return
        launchFirst(
            "No browser found. Get NeuroPad $version from GitHub on a phone or computer.",
            Intent(Intent.ACTION_VIEW, Uri.parse(Updates.page(version))),
        )
    }

    // ---- Lifecycle -----------------------------------------------------------------------

    fun onResume() {
        refreshUsb()
        refreshPhoneState()
        paired = settings.paired
        val pm = context.getSystemService(PowerManager::class.java)
        batteryExempt = Build.VERSION.SDK_INT < 23 || pm.isIgnoringBatteryOptimizations(context.packageName)
        viewModelScope.launch(Dispatchers.IO) {
            ensureLink()
            refreshChecksBlocking()
        }
        if (accessMode != AccessMode.ROOT) startDiscovery()
        watchLink()
    }

    fun onPause() {
        linkWatch?.cancel()
        search?.cancel()
        stopDiscovery()
    }

    private var linkWatch: Job? = null

    /** Notices a link that Android cut while the app is on screen, and picks it up again. */
    private fun watchLink() {
        linkWatch?.cancel()
        linkWatch = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                delay(LINK_CHECK_MS)
                if (busy != null) continue
                if (BridgeState.adb.value is AdbStatus.Connected) {
                    ensureLink()
                } else if (PhoneVirtualPcHost.portAnswers() != port5555Open) {
                    // A computer has just opened the port, or Android closed it.
                    refreshPhoneState()
                    ensureLink()
                }
            }
        }
    }

    /**
     * Shows the connection that exists, or makes it again when that needs nothing from the user.
     * The link belongs to the phone, not to the option selected on the Connection page.
     */
    private suspend fun ensureLink() {
        if (VirtualPc.state.value.running) return
        val manager = try {
            AdbConnectionManager.get(context)
        } catch (_: Throwable) {
            return
        }
        val connected = try {
            manager.isConnected
        } catch (_: Throwable) {
            false
        }
        val shown = BridgeState.adb.value
        if (connected) {
            if (shown !is AdbStatus.Connected && shown !is AdbStatus.Connecting) BridgeState.adb.value = AdbStatus.Connected(manager.port)
            return
        }
        if (shown is AdbStatus.Connecting) return
        if (shown is AdbStatus.Connected) BridgeState.adb.value = AdbStatus.Disconnected
        // A running bridge makes its own connection, and root needs none.
        if (accessMode == AccessMode.ROOT || BridgeState.status.value.isActive) return
        // On a port that never accepted NeuroPad, Android would ask the user; that needs a tap on Connect.
        val port = PhoneVirtualPcHost.openLinks(settings, ask = false).firstOrNull()
        if (port != null) withContext(Dispatchers.Main) { connectAdb(port, quiet = true) } else searchQuietly()
    }

    /** Wireless debugging is on and paired, so its port is worth looking for. */
    private val canSearch: Boolean get() = settings.paired && wirelessDebugging && (onWifi || hotspotOffline)

    private var search: Job? = null

    /** Looks for the Wireless debugging port in the background, for phones that never announce it. */
    private fun searchQuietly() {
        if (!canSearch || search?.isActive == true) return
        search = viewModelScope.launch(Dispatchers.IO) {
            delay(ANNOUNCE_MS)
            val adb = BridgeState.adb.value
            if (adb is AdbStatus.Connected || adb is AdbStatus.Connecting || busy != null || VirtualPc.state.value.running) return@launch
            val port = runInterruptible { AdbPortFinder.find() }
            if (port <= 0) return@launch
            settings.wirelessPort = port
            linkOpen = true
            ensureLink()
        }
    }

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
        if (VirtualPc.state.value.running) return // it searches by itself
        if (discovery == null) {
            discovery = AdbDiscovery(context, object : AdbDiscovery.Listener {
                override fun onConnectPort(port: Int) {
                    settings.wirelessPort = port
                    if (settings.paired) viewModelScope.launch(Dispatchers.IO) { ensureLink() }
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
        if (starting?.isActive == true) return
        refreshUsb()
        starting = viewModelScope.launch {
            val linked = accessMode == AccessMode.ROOT || BridgeState.adb.value is AdbStatus.Connected ||
                withContext(Dispatchers.IO) { PhoneVirtualPcHost.openLinks(settings) }.isNotEmpty()
            if (!linked && !canSearch) {
                say("Set up the connection first.")
                navigate.tryEmit(TAB_CONNECTION)
            } else if (detectedPad == null) {
                say("Connect your gamepad first, by USB or Bluetooth.")
            } else if (!profileChosen) {
                say("Choose what games should see first.")
                navigate.tryEmit(TAB_CONTROLLER)
            } else if (!linked) {
                findPortThenConnect(quiet = false, thenStart = true)
            } else {
                GamepadBridgeService.start(context)
            }
        }
    }

    private var starting: Job? = null

    /** False while the setup on the Connection page still has to be done. */
    val linkReady: Boolean get() = accessMode == AccessMode.ROOT || linkOpen

    fun selectProfile(value: EmulationProfile) {
        if (value == profile && profileChosen) return
        profile = value
        settings.profile = value
        profileChosen = true
        // Turning on had failed because this was still open, see GamepadBridgeService.
        if (BridgeState.status.value is BridgeStatus.Failed) BridgeState.status.value = BridgeStatus.Stopped
        if (GamepadBridgeService.isRunning) {
            say("Games now see your gamepad as ${value.console}")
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
            say("Turn NeuroPad on with the gamepad connected to test rumble.")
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
    fun updateSwapMotors(value: Boolean) { swapMotors = value; settings.swapMotors = value; GamepadBridgeService.reload(context) }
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
        if (GamepadBridgeService.isRunning) say("Applies the next time you turn NeuroPad on.")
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
                    say("Root access was not granted. Is this device rooted?")
                }
            }
        } else {
            applyAccessMode(mode)
        }
    }

    /** Only changes which setup steps are shown. A working link, and a running bridge, stay as they are. */
    private fun applyAccessMode(mode: AccessMode) {
        if (mode != AccessMode.PORT_5555 && VirtualPc.state.value.running) stopVirtualPc()
        accessMode = mode
        settings.accessMode = mode
        if (mode != AccessMode.WIRELESS_DEBUGGING) {
            hotspotOffline = false
            settings.hotspotOffline = false
        }
        if (mode == AccessMode.ROOT) stopDiscovery() else startDiscovery()
        viewModelScope.launch(Dispatchers.IO) { ensureLink() }
    }

    private fun dropLink(): Job = viewModelScope.launch(Dispatchers.IO) {
        try {
            AdbConnectionManager.get(context).disconnect()
        } catch (_: Throwable) {
        }
        BridgeState.adb.value = AdbStatus.Disconnected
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
            say("Pair first, or enter the port by hand.")
            return
        }
        if (BridgeState.adb.value is AdbStatus.Connecting) return
        if (!quiet) busy = "Connecting"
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
                            "Port 5555 is open, but Android did not accept NeuroPad. If Android asks to allow debugging, tap Allow, then try again."
                        hasVirtualPc -> "Port 5555 is closed. Open it first."
                        else -> "Port 5555 is closed. Open it from a computer first."
                    }
                }
            }
            busy = null
            if (error == null) {
                if (target != PhoneVirtualPcHost.PORT) settings.wirelessPort = target
                if (target == PhoneVirtualPcHost.PORT) settings.port5555Accepted = true
                BridgeState.adb.value = AdbStatus.Connected(target)
                linkOpen = true
                if (!quiet) say("Connected")
                if (thenStart) GamepadBridgeService.start(context)
            } else {
                // Any other connection will do. The current Wireless debugging port may also have been
                // announced while this attempt, on an older one, was running.
                val other = settings.wirelessPort.takeIf { it > 0 && it != target && settings.paired && accessMode != AccessMode.ROOT }
                val answers = withContext(Dispatchers.IO) { (other ?: target).let { it != PhoneVirtualPcHost.PORT && AdbPortFinder.isWirelessAdb(it) } }
                if (other != null && answers) {
                    BridgeState.adb.value = AdbStatus.Disconnected
                    connectAdb(other, quiet, thenStart)
                    return@launch
                }
                // Android changes the port every time Wireless debugging is switched on.
                if (port == 0 && !answers && accessMode == AccessMode.WIRELESS_DEBUGGING && settings.paired) {
                    BridgeState.adb.value = AdbStatus.Disconnected
                    findPortThenConnect(quiet, thenStart)
                    return@launch
                }
                BridgeState.adb.value = AdbStatus.Failed(error)
                if (!quiet) say("Could not connect: $error")
            }
        }
    }

    /** For phones that never announce the Wireless debugging port to apps. */
    private fun findPortThenConnect(quiet: Boolean, thenStart: Boolean) {
        if (!quiet) busy = "Looking for Wireless debugging"
        viewModelScope.launch {
            val port = withContext(Dispatchers.IO) { AdbPortFinder.find() }
            busy = null
            if (port > 0) {
                settings.wirelessPort = port
                connectAdb(port, quiet, thenStart)
            } else if (!quiet) {
                say("Wireless debugging was not found. Turn it on in Developer options, then try again.")
                if (thenStart) navigate.tryEmit(TAB_CONNECTION)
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
        VirtualPc.state.value = VirtualPc.State(VirtualPc.Phase.STARTING)
        applyAccessMode(AccessMode.PORT_5555)
        search?.cancel()
        stopDiscovery()
        val oldLinkClosed = dropLink()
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
                if (VirtualPc.state.value.phase == VirtualPc.Phase.DONE) say("Connected. Port 5555 stays open until Android restarts.")
                startDiscovery()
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

    fun openBluetoothSettings() =
        launchFirst("Pair your gamepad in the Bluetooth settings.", Intent(SystemSettings.ACTION_BLUETOOTH_SETTINGS))

    fun openWifiSettings() = launchFirst("Connect to Wi-Fi in the system settings.", Intent(SystemSettings.ACTION_WIFI_SETTINGS))

    fun openDeveloperOptions() = launchFirst(
        "Open Developer options from the system settings.",
        Intent(SystemSettings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
    )

    /** Without notifications there is no box to type the pairing code into. */
    fun openNotificationSettings() {
        // A toast stays visible over the system settings that open now.
        Toast.makeText(context, "Allow notifications for NeuroPad: the pairing code is typed into one. Then start again.", Toast.LENGTH_LONG).show()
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
                wentToOtherScreen = true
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
            val file = withContext(Dispatchers.IO) { reportFile(report ?: Diagnostics.buildReport(context)) }
            share(file, "text/plain", "Share diagnostics")
        }
    }

    private fun reportFile(text: String) = File(context.cacheDir, "shared").apply { mkdirs() }
        .resolve("neuropad_diagnostics.txt").apply { writeText(text) }

    /** Opens the user's email app with a message to the developer and the report attached. */
    fun writeReportEmail() {
        reporting = false
        busy = "Collecting diagnostics"
        viewModelScope.launch {
            try {
                val (subject, body, file) = withContext(Dispatchers.IO) {
                    val text = try {
                        Diagnostics.buildReport(context)
                    } catch (e: Throwable) { // a message without a report is still better than none
                        "Could not build the report: $e"
                    }
                    Triple(Diagnostics.title(context), ReportEmail.body(Diagnostics.summary(context)), reportFile(text))
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                launchFirst(
                    "No app found that can send the report.",
                    ReportEmail.intent(subject, body, uri),
                    Intent.createChooser(ReportEmail.intent(subject, body, uri, emailAppsOnly = false), "Send the report"),
                )
            } catch (e: Exception) {
                say("Could not write the report: ${e.message}")
            } finally {
                busy = null
            }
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
            wentToOtherScreen = true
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
        private const val LINK_CHECK_MS = 3_000L
        /** Android usually announces the Wireless debugging port within this time. */
        private const val ANNOUNCE_MS = 2000L
        private const val WIRELESS_DEBUGGING_KEY = "adb_wifi_enabled"
        const val TAB_HOME = 0
        const val TAB_CONTROLLER = 1
        const val TAB_SETTINGS = 2
        /** From here on: pages without a tab of their own. */
        const val TAB_CONNECTION = 3
        const val TAB_SUPPORT = 4

        private const val UPDATE_CHECK_MS = 24 * 60 * 60 * 1000L
        private const val UPDATE_RETRY_MS = 15 * 60 * 1000L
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
