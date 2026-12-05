"""Build the same-package, real-Application conversation topology device test host.

Set GRADLE_USER_HOME/JAVA_HOME for the local Android build environment first.
The topologyverification application ID is separate from all daily-use profiles.
Generated sources, manifest and init script stay in build/topology-device-host/.
After installation, run ConversationTopologyDeviceTest with AndroidJUnitRunner;
force-stop the isolated package and rerun #zVerifyColdRestart for process restart coverage.
"""

from pathlib import Path
import json
import shutil
import subprocess


def main():
    root = Path(__file__).resolve().parents[2]
    scratch = root / "build/topology-device-host"
    source = scratch / "src"
    relative = Path("app/androidrik/rikkahub/data/repository/ConversationTopologyDeviceTest.kt")
    target = source / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(root / "app/src/androidTest/java" / relative, target)
    manifest = (root / "app/src/debug/AndroidManifest.xml").read_text(encoding="utf-8")
    manifest = manifest.replace("</manifest>", '''
    <instrumentation android:name="androidx.test.runner.AndroidJUnitRunner"
        android:targetPackage="app.androidrik.rikkahub.topologyverification.debug" />
</manifest>''')
    (scratch / "AndroidManifest.xml").write_text(manifest, encoding="utf-8")
    init = '''
gradle.beforeProject { project ->
    if (project.name == 'app') {
        project.plugins.withId('com.android.application') {
            project.androidComponents.finalizeDsl { dsl ->
                dsl.defaultConfig.applicationId = 'app.androidrik.rikkahub.topologyverification'
            }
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
'''.replace("@SOURCE@", source.as_posix()).replace("@MANIFEST@", (scratch / "AndroidManifest.xml").as_posix())
    script = scratch / "host.init.gradle"
    script.write_text(init, encoding="utf-8")
    subprocess.run([
        str(root / "gradlew.bat"), ":app:assembleDebug", "-PnativeIsolatedTests=true",
        "--init-script", str(script), "--no-configuration-cache", "--offline",
        "--max-workers=2", "--console=plain",
    ], cwd=root, check=True)
    metadata = root / "app/build/outputs/apk/debug/output-metadata.json"
    info = json.loads(metadata.read_text(encoding="utf-8"))
    if info["applicationId"] != "app.androidrik.rikkahub.topologyverification.debug":
        raise RuntimeError("Unexpected application ID; do not install the APK")
    print("Verified isolated application ID:", info["applicationId"])


if __name__ == "__main__":
    main()
