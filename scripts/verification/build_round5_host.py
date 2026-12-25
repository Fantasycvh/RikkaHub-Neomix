"""Build a same-package, isolated device test host for Round 5 UI & migration verification.

Application ID: app.androidrik.rikkahub.round5verification.debug (separate from daily-use packages).
Generated files stay in build/round5-device-host/.
"""

from pathlib import Path
import hashlib
import json
import shutil
import subprocess


TEST_FILES = (
    "app/androidrik/rikkahub/data/db/migrations/Migration_91_92_Test.kt",
    "app/androidrik/rikkahub/ui/pages/chat/Round5SessionControlDeviceTest.kt",
    "app/androidrik/rikkahub/ui/components/ai/HubRingImePreservationTest.kt",
    "app/androidrik/rikkahub/ui/pages/chat/ChatDrawerNavigationTest.kt",
    "app/androidrik/rikkahub/ui/pages/home/HomeHubTabDeviceTest.kt",
)


def main():
    root = Path(__file__).resolve().parents[2]
    profile = "round5verification"
    package = f"app.androidrik.rikkahub.{profile}.debug"
    scratch = root / "build/round5-device-host"
    source = scratch / "src"
    if source.exists():
        shutil.rmtree(source)
    source.mkdir(parents=True, exist_ok=True)

    for rel in TEST_FILES:
        rel_path = Path(rel)
        target = source / rel_path
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(root / "app/src/androidTest/java" / rel_path, target)

    manifest = (root / "app/src/debug/AndroidManifest.xml").read_text(encoding="utf-8")
    manifest = manifest.replace(
        "</manifest>",
        f"""
    <instrumentation android:name="androidx.test.runner.AndroidJUnitRunner"
        android:targetPackage="{package}" />
</manifest>""",
    )
    manifest_path = scratch / "AndroidManifest.xml"
    manifest_path.write_text(manifest, encoding="utf-8")

    init = """
gradle.beforeProject { project ->
    if (project.name == 'app') {
        project.plugins.withId('com.android.application') {
            project.androidComponents.finalizeDsl { dsl ->
                dsl.defaultConfig.applicationId = 'app.androidrik.rikkahub.@PROFILE@'
            }
            project.android.sourceSets.getByName('debug').java.srcDir('@SOURCE@')
            project.android.sourceSets.getByName('debug').kotlin.srcDir('@SOURCE@')
            project.android.sourceSets.getByName('debug').assets.srcDir(new File(project.projectDir, 'schemas'))
            project.android.sourceSets.getByName('debug').manifest.srcFile('@MANIFEST@')
            def catalog = project.extensions.getByType(org.gradle.api.artifacts.VersionCatalogsExtension).named('libs')
            ['androidx-junit', 'androidx-espresso-core', 'androidx-ui-test-junit4', 'androidx-room-testing'].each { alias ->
                project.dependencies.add('debugImplementation', catalog.findLibrary(alias).get())
            }
        }
    }
}
""".replace("@SOURCE@", source.as_posix()).replace("@MANIFEST@", manifest_path.as_posix()).replace("@PROFILE@", profile)
    script = scratch / "host.init.gradle"
    script.write_text(init, encoding="utf-8")

    subprocess.run(
        [
            str(root / "gradlew.bat"),
            ":app:assembleDebug",
            "-PnativeIsolatedTests=true",
            "--init-script",
            str(script),
            "--no-configuration-cache",
            "--console=plain",
        ],
        cwd=root,
        check=True,
    )

    metadata = root / "app/build/outputs/apk/debug/output-metadata.json"
    info = json.loads(metadata.read_text(encoding="utf-8"))
    if info["applicationId"] != package:
        raise RuntimeError(f"Unexpected application ID: {info['applicationId']}; do not install the APK")

    apk = root / "app/build/outputs/apk/debug/app-arm64-v8a-debug.apk"
    sha256 = hashlib.sha256(apk.read_bytes()).hexdigest()
    print("Verified isolated application ID:", info["applicationId"])
    print("APK SHA-256:", sha256)


if __name__ == "__main__":
    main()
