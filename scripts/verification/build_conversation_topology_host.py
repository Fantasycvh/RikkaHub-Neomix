"""Build a same-package, real-Application isolated device test host.

Set GRADLE_USER_HOME/JAVA_HOME for the local Android build environment first.
Default: conversation topology suite, application ID topologyverification.debug.
--suite guards: review guard suite, application ID guardverification.debug.
Both are separate from daily-use profiles. Generated files stay in build/<suite>-device-host/.
After installation, run the selected test classes with AndroidJUnitRunner;
force-stop and rerun the suite's cold-restart method for process restart coverage.
"""

from pathlib import Path
import argparse
import json
import shutil
import subprocess


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--suite", choices=("topology", "guards"), default="topology")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    guard_suite = args.suite == "guards"
    profile = "guardverification" if guard_suite else "topologyverification"
    package = f"app.androidrik.rikkahub.{profile}.debug"
    scratch = root / f"build/{args.suite}-device-host"
    source = scratch / "src"
    relative = Path("app/androidrik/rikkahub/security/ReviewGuardDeviceTest.kt" if guard_suite else
                    "app/androidrik/rikkahub/data/repository/ConversationTopologyDeviceTest.kt")
    target = source / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(root / "app/src/androidTest/java" / relative, target)
    if guard_suite:
        regression = Path("app/androidrik/rikkahub/data/ai/tools/ReviewGuardRegressionTest.kt")
        regression_target = source / regression
        regression_target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(root / "app/src/test/java" / regression, regression_target)
    manifest = (root / "app/src/debug/AndroidManifest.xml").read_text(encoding="utf-8")
    manifest = manifest.replace("</manifest>", '''
    <instrumentation android:name="androidx.test.runner.AndroidJUnitRunner"
        android:targetPackage="@PACKAGE@" />
</manifest>'''.replace("@PACKAGE@", package))
    (scratch / "AndroidManifest.xml").write_text(manifest, encoding="utf-8")
    init = '''
gradle.beforeProject { project ->
    if (project.name == 'app') {
        project.plugins.withId('com.android.application') {
            project.androidComponents.finalizeDsl { dsl ->
                dsl.defaultConfig.applicationId = 'app.androidrik.rikkahub.@PROFILE@'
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
'''.replace("@SOURCE@", source.as_posix()).replace("@MANIFEST@", (scratch / "AndroidManifest.xml").as_posix()).replace("@PROFILE@", profile)
    script = scratch / "host.init.gradle"
    script.write_text(init, encoding="utf-8")
    subprocess.run([
        str(root / "gradlew.bat"), ":app:assembleDebug", "-PnativeIsolatedTests=true",
        "--init-script", str(script), "--no-configuration-cache", "--offline",
        "--max-workers=2", "--console=plain",
    ], cwd=root, check=True)
    metadata = root / "app/build/outputs/apk/debug/output-metadata.json"
    info = json.loads(metadata.read_text(encoding="utf-8"))
    if info["applicationId"] != package:
        raise RuntimeError("Unexpected application ID; do not install the APK")
    print("Verified isolated application ID:", info["applicationId"])


if __name__ == "__main__":
    main()
