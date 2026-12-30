"""Generates the small XML resources and the vector icon of the NeuroPad app.

The launcher icon, its monochrome variant, docs/logo.svg and the status-bar icon all
share one drawing, so they are produced from a single path definition here.

    python scripts/gen_resources.py
"""
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app" / "src" / "main" / "res"

# A phone held in a mobile gamepad, with an N-shaped pulse on its screen, on a 108x108 viewport.
LEFT = (
    "M36.6,40 H31.5 C26,40 23.2,43.4 22.4,48.4 L20.1,63 C19.2,69 22.2,72.6 26,72.6 C29.3,72.6 31.1,70.2 3"
    "2.4,67.4 C33.6,64.8 34.4,63.6 36.6,63.6 Z"
)
RIGHT = (
    "M 71.4 40 H 76.5 C 82 40 84.8 43.4 85.6 48.4 L 87.9 63 C 88.8 69 85.8 72.6 82 72.6 C 78.7 72.6 76.9 "
    "70.2 75.6 67.4 C 74.4 64.8 73.6 63.6 71.4 63.6 Z"
)
LEFT_DETAILS = (
    "M26.6,48a3,3 0,1 0,6 0a3,3 0,1 0,-6 0zM28.35,54.3h2.1v2.05h2.05v2.1h-2.05v2.05h-2.1v-2.05h-2.05v-2.1"
    "h2.05z"
)
RIGHT_DETAILS = (
    "M77.15,44.8a1.25,1.25 0,1 0,2.5 0a1.25,1.25 0,1 0,-2.5 0zM77.15,50.4a1.25,1.25 0,1 0,2.5 0a1.25,1.25"
    " 0,1 0,-2.5 0zM74.35,47.6a1.25,1.25 0,1 0,2.5 0a1.25,1.25 0,1 0,-2.5 0zM79.95,47.6a1.25,1.25 0,1 0,2"
    ".5 0a1.25,1.25 0,1 0,-2.5 0zM75.6,57.4a3,3 0,1 0,6 0a3,3 0,1 0,-6 0z"
)
PHONE = (
    "M42,40H66a3.4,3.4 0,0 1,3.4 3.4V60.2a3.4,3.4 0,0 1,-3.4 3.4H42a3.4,3.4 0,0 1,-3.4 -3.4V43.4a3.4,3.4 "
    "0,0 1,3.4 -3.4z"
)
PHONE_OUTLINE = (
    "M42.5,41.3H65.5a2.6,2.6 0,0 1,2.6 2.6V59.7a2.6,2.6 0,0 1,-2.6 2.6H42.5a2.6,2.6 0,0 1,-2.6 -2.6V43.9a"
    "2.6,2.6 0,0 1,2.6 -2.6z"
)
PULSE = "M42.8,52.2h3.8l2.9,-6.2l9,12.2l2.9,-6h3.8"

NAVY = "#FF141A33"

HEAD = '<?xml version="1.0" encoding="utf-8"?>\n'
VECTOR = (
    '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
    '    android:width="{size}dp" android:height="{size}dp"\n'
    '    android:viewportWidth="108" android:viewportHeight="108">\n{body}</vector>\n'
)


def group(scale: float, body: str) -> str:
    return (
        f'    <group android:pivotX="54" android:pivotY="56.3" android:scaleX="{scale}" android:scaleY="{scale}" android:translateY="-2.3">\n'
        f"{body}    </group>\n"
    )


def fill(color: str, path: str) -> str:
    return f'        <path android:fillColor="{color}" android:fillType="evenOdd"\n            android:pathData="{path}" />\n'


def stroke(color: str, path: str, width: float) -> str:
    return (
        f'        <path android:strokeColor="{color}" android:strokeWidth="{width}" android:strokeLineCap="round" android:strokeLineJoin="round"\n'
        f'            android:pathData="{path}" />\n'
    )


def color_logo() -> str:
    return (
        fill("#FF8F73FF", LEFT) + fill("#FF2CD5EE", RIGHT) + fill(NAVY, LEFT_DETAILS + RIGHT_DETAILS)
        + fill("#FFFFFFFF", PHONE) + stroke(NAVY, PULSE, 2.7)
    )


def flat_logo(color: str) -> str:
    """One colour, for themed icons and the status bar: the sticks and buttons are holes."""
    return (
        fill(color, LEFT + LEFT_DETAILS) + fill(color, RIGHT + RIGHT_DETAILS)
        + stroke(color, PHONE_OUTLINE, 2.6) + stroke(color, PULSE, 2.7)
    )


FILES = {
    "values/strings.xml": HEAD + (
        "<resources>\n"
        '    <string name="app_name">NeuroPad</string>\n'
        '    <string name="tile_label">NeuroPad</string>\n'
        "</resources>\n"
    ),
    "values/colors.xml": HEAD + (
        "<resources>\n"
        '    <color name="np_background">#0E1326</color>\n'
        '    <color name="np_primary">#8F73FF</color>\n'
        "</resources>\n"
    ),
    "values/themes.xml": HEAD + (
        "<resources>\n"
        '    <style name="Theme.NeuroPad" parent="android:Theme.Material.NoActionBar">\n'
        '        <item name="android:windowBackground">@color/np_background</item>\n'
        '        <item name="android:statusBarColor">@color/np_background</item>\n'
        '        <item name="android:navigationBarColor">@color/np_background</item>\n'
        '        <item name="android:colorAccent">@color/np_primary</item>\n'
        "    </style>\n"
        "</resources>\n"
    ),
    "xml/file_paths.xml": HEAD + '<paths>\n    <cache-path name="shared" path="shared/" />\n</paths>\n',
    "xml/device_filter.xml": HEAD + (
        "<!-- Devices that offer to open NeuroPad when plugged in (same list as 1.0). -->\n"
        "<resources>\n"
        "    <!-- Xbox 360 wired controller and anything exposing an XInput interface -->\n"
        '    <usb-device vendor-id="1118" product-id="654" />\n'
        '    <usb-device class="255" subclass="93" protocol="1" />\n'
        '    <usb-device class="255" subclass="93" protocol="129" />\n'
        "    <!-- GameSir -->\n"
        '    <usb-device vendor-id="13623" />\n'
        "    <!-- Other vendors that ship XInput pads -->\n"
        + "".join(f'    <usb-device vendor-id="{v}" />\n' for v in (12068, 4614, 9414, 3695, 1848, 5426, 3853))
        + "</resources>\n"
    ),
    "mipmap-anydpi-v26/ic_launcher.xml": HEAD + (
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <background android:drawable="@drawable/ic_launcher_background" />\n'
        '    <foreground android:drawable="@drawable/ic_launcher_foreground" />\n'
        '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n'
        "</adaptive-icon>\n"
    ),
    # Android 7.x has no adaptive icons: stack the same two layers in a plain layer list.
    "mipmap/ic_launcher.xml": HEAD + (
        '<layer-list xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <item android:drawable="@drawable/ic_launcher_background" />\n'
        '    <item android:drawable="@drawable/ic_launcher_foreground" />\n'
        "</layer-list>\n"
    ),
    "drawable/ic_launcher_background.xml": HEAD + VECTOR.format(
        size=108, body=f'    <path android:fillColor="{NAVY}" android:pathData="M0,0h108v108h-108z" />\n',
    ),
    "drawable/ic_launcher_foreground.xml": HEAD + VECTOR.format(size=108, body=group(0.93, color_logo())),
    "drawable/ic_launcher_monochrome.xml": HEAD + VECTOR.format(size=108, body=group(0.93, flat_logo("#FF000000"))),
    "drawable/ic_stat_neuropad.xml": HEAD + VECTOR.format(size=24, body=group(1.55, flat_logo("#FFFFFFFF"))),
}

LOGO_SVG = f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" width="216" height="216" role="img" aria-label="NeuroPad">
  <rect width="108" height="108" rx="26" fill="#141A33"/>
  <g transform="translate(54 54) scale(1.3) translate(-54 -56.3)">
    <path fill="#8F73FF" d="{LEFT}"/>
    <path fill="#2CD5EE" d="{RIGHT}"/>
    <path fill="#141A33" d="{LEFT_DETAILS}{RIGHT_DETAILS}"/>
    <path fill="#FFFFFF" d="{PHONE}"/>
    <path fill="none" stroke="#141A33" stroke-width="2.7" stroke-linecap="round" stroke-linejoin="round" d="{PULSE}"/>
  </g>
</svg>
'''

if __name__ == "__main__":
    for rel, text in FILES.items():
        target = RES / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text, encoding="utf-8", newline="\n")
        print("wrote", target.relative_to(ROOT).as_posix())
    (ROOT / "docs" / "logo.svg").write_text(LOGO_SVG, encoding="utf-8", newline="\n")
    print("wrote docs/logo.svg")
