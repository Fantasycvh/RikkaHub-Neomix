"""Build an isolated same-package host for the memory check-in or shared library tests.

Generated sources/manifest stay in build/. No production source sets or dependencies change.
The host deliberately uses plain Application through MemoryIsolationTestRunner.
"""
from pathlib import Path
import argparse
import shutil
import subprocess


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--native-host", action="store_true", help="Reuse the separate nativeverification app ID")
    parser.add_argument("--shared", action="store_true", help="Run the shared memory suite in backupverification")
    parser.add_argument("--gradle-home", help="Gradle user home with offline dependencies")
    args = parser.parse_args()
    if args.shared and args.native_host:
        parser.error("Shared memory verification requires the backupverification host")
    target_package = "app.androidrik.rikkahub.nativeverification.debug" if args.native_host else "app.androidrik.rikkahub.backupverification.debug"
    root = Path(__file__).resolve().parents[2]
    scratch = root / ("build/shared-memory/host" if args.shared else "build/memory-follow-up/host")
    source = scratch / "src"
    source.mkdir(parents=True, exist_ok=True)
    cases = [
        "data/repository/SharedMemoryInstrumentedTest.kt",
        "data/sync/lan/SharedMemorySyncTest.kt",
        "data/sync/repo/DatabaseObjectRealSchemaInstrumentedTest.kt",
        "ui/pages/setting/memory/SharedMemoryUiTest.kt",
        "data/ai/SharedMemoryChatTest.kt",
    ] if args.shared else ["data/ai/MemoryFollowUpAcceptanceTest.kt"]
    for case in cases + ["data/repository/MemoryIsolationTestRunner.kt"]:
        relative = "app/androidrik/rikkahub/" + case
        target = source / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(root / "app/src/androidTest/java" / relative, target)
    manifest = (root / "app/src/debug/AndroidManifest.xml").read_text(encoding="utf-8")
    manifest = manifest.replace("</manifest>", '''
    <instrumentation android:name="app.androidrik.rikkahub.data.repository.MemoryIsolationTestRunner"
        android:targetPackage="@TARGET@" />
</manifest>'''.replace("@TARGET@", target_package))
    (scratch / "AndroidManifest.xml").write_text(manifest, encoding="utf-8")
    init = r'''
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
            project.dependencies.add('debugImplementation', 'androidx.test:runner:1.7.0')
            @SHARED@
        }
    }
}
'''.replace("@SOURCE@", source.as_posix()).replace("@MANIFEST@", (scratch / "AndroidManifest.xml").as_posix())
    script = scratch / "host.init.gradle"
    init = init.replace("@SHARED@", """
            project.android.sourceSets.getByName('debug').assets.srcDir(project.file('schemas'))
            project.dependencies.add('debugImplementation', catalog.findLibrary('androidx-room-testing').get())
    """ if args.shared else "")
    script.write_text(init, encoding="utf-8")
    home = ["-g", args.gradle_home] if args.gradle_home else []
    subprocess.run([str(root / "gradlew.bat"), *home, ":app:assembleDebug", "-PnativeIsolatedTests=true" if args.native_host else "-PbackupIsolatedTests=true",
                    "--init-script", str(script), "--no-configuration-cache", "--offline",
                    "--max-workers=2", "--console=plain"], cwd=root, check=True)


if __name__ == "__main__":
    main()
