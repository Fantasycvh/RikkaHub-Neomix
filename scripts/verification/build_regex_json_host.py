"""Build regex JSON Compose acceptance tests into an isolated same-package host.

Reuses the PJX110 workaround from build_ime_anchor_host.py. Generated sources,
manifest and Gradle init stay in build/regex-json-host; regular/release builds
are unchanged. Install only after checking the printed application ID.
"""
from pathlib import Path
import json
import shutil
import subprocess


def main():
    root = Path(__file__).resolve().parents[2]
    scratch = root / "build/regex-json-host"
    source = scratch / "src"
    relative = Path("app/androidrik/rikkahub/ui/pages/assistant/detail/RegexJsonExportDeviceTest.kt")
    target = source / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(root / "app/src/androidTest/java" / relative, target)
    package = "app.androidrik.rikkahub.nativeverification.debug"
    manifest = (root / "app/src/debug/AndroidManifest.xml").read_text(encoding="utf-8")
    manifest = manifest.replace("</manifest>", f'''
    <instrumentation android:name="androidx.test.runner.AndroidJUnitRunner"
        android:targetPackage="{package}" />
</manifest>''')
    manifest_path = scratch / "AndroidManifest.xml"
    manifest_path.write_text(manifest, encoding="utf-8")
    init = '''
gradle.beforeProject { project ->
    if (project.path == ':app') {
        project.plugins.withId('com.android.application') {
            project.android.sourceSets.getByName('debug').java.srcDir('@SOURCE@')
            project.android.sourceSets.getByName('debug').kotlin.srcDir('@SOURCE@')
            project.android.sourceSets.getByName('debug').manifest.srcFile('@MANIFEST@')
            def catalog = project.extensions.getByType(org.gradle.api.artifacts.VersionCatalogsExtension).named('libs')
            ['androidx-junit', 'androidx-espresso-core', 'androidx-ui-test-junit4'].each { alias ->
                project.dependencies.add('debugImplementation', catalog.findLibrary(alias).get())
            }
        }
    }
}
'''.replace("@SOURCE@", source.as_posix()).replace("@MANIFEST@", manifest_path.as_posix())
    script = scratch / "host.init.gradle"
    script.write_text(init, encoding="utf-8")
    subprocess.run([
        str(root / "gradlew.bat"), ":app:assembleDebug", "-PnativeIsolatedTests=true",
        "--init-script", str(script), "--no-configuration-cache", "--offline",
        "--max-workers=2", "--console=plain",
    ], cwd=root, check=True)
    metadata = json.loads((root / "app/build/outputs/apk/debug/output-metadata.json").read_text(encoding="utf-8"))
    if metadata["applicationId"] != package:
        raise RuntimeError("Unexpected application ID; do not install the APK")
    print("Verified isolated same-package host:", package)


if __name__ == "__main__":
    main()
