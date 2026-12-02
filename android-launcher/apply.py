"""Install the Kirby launcher overlay into an upstream RecompCore checkout."""
from pathlib import Path
import argparse
import shutil

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("checkout", type=Path)
args = parser.parse_args()
here = Path(__file__).resolve().parent
main = args.checkout / "Source/Android/app/src/main"
manifest = main / "AndroidManifest.xml"
xml = manifest.read_text()
activity = ".activities.KirbyActivity"
if activity not in xml:
    old = 'android:name=".ui.main.MainActivity"'
    if xml.count(old) != 1:
        parser.error("upstream main activity not recognized")
    xml = xml.replace(old, 'android:name=".ui.main.MainActivity" android:exported="true" />\n\n        <activity\n            android:name=".activities.KirbyActivity"')
    xml = xml.replace('android:theme="@style/Theme.Dolphin.Splash.Main"', 'android:theme="@style/Theme.Dolphin.Main"')
    manifest.write_text(xml)
activities = main / "java/org/dolphinemu/dolphinemu/activities"
for filename in ("KirbyActivity.kt", "KirbyDisplay.kt", "KirbyThemeViews.kt"):
    shutil.copy2(here / filename, activities)
emulation = activities / "EmulationActivity.kt"
source = emulation.read_text()
if "private val kirbyDisplay" not in source:
    start = "    override fun onResume() {"
    stop = "        super.onStop()"
    if source.count(start) != 1 or source.count(stop) != 1:
        parser.error("upstream display lifecycle not recognized")
    source = source.replace(start, """    private val kirbyDisplay by lazy { KirbyDisplay(this) }

    override fun onStart() {
        super.onStart()
        kirbyDisplay.start()
    }

""" + start)
    source = source.replace(stop, "        kirbyDisplay.stop()\n" + stop)
if "kirbyDisplay.update()" not in source:
    update = "    private fun updateDisplaySettings() {"
    if source.count(update) != 1:
        parser.error("upstream display settings hook not recognized")
    source = source.replace(update, update + "\n        kirbyDisplay.update()")
launch = "            activity.startActivity(launcher)"
on_display = """            val options = android.app.ActivityOptions.makeBasic()
            if (android.os.Build.VERSION.SDK_INT >= 26)
                options.launchDisplayId = activity.windowManager.defaultDisplay.displayId
            activity.startActivity(launcher, options.toBundle())"""
source = source.replace(launch, on_display)
emulation.write_text(source)
(main / "assets").mkdir(exist_ok=True)
profile = here.parent / "RPClassic-Sideways.ini"
if not profile.is_file():
    profile = here.parents[1] / "RPClassic-Sideways.ini"
shutil.copy2(profile, main / "assets" / "RPClassic-Sideways.ini")

shaders_src = here / "shaders"
if shaders_src.is_dir():
    assets_shaders = main / "assets/kirby_shaders"
    sys_shaders = args.checkout / "Data/Sys/Shaders"
    assets_shaders.mkdir(parents=True, exist_ok=True)
    sys_shaders.mkdir(parents=True, exist_ok=True)
    for glsl in sorted(shaders_src.glob("*.glsl")):
        shutil.copy2(glsl, assets_shaders / glsl.name)
        shutil.copy2(glsl, sys_shaders / glsl.name)

resources = main / "res/drawable-nodpi"
resources.mkdir(exist_ok=True)
shutil.copy2(here / "game_icon.png", resources / "kirby_icon.png")
shutil.copy2(here / "game_banner.png", resources / "kirby_banner.png")
shutil.copy2(here / "kirby_backdrop.jpg", resources / "kirby_backdrop.jpg")
shutil.copy2(here / "kirby_cover.jpg", resources / "kirby_cover.jpg")
xml = manifest.read_text()
xml = xml.replace('android:icon="@mipmap/ic_launcher"', 'android:icon="@drawable/kirby_icon"')
xml = xml.replace('android:banner="@drawable/banner_tv"', 'android:banner="@drawable/kirby_banner"')
manifest.write_text(xml)
