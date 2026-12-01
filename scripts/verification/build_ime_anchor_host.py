"""Build the IME/anchor Compose regressions into an isolated device-test host."""
from pathlib import Path
import shutil
import subprocess


def main():
    root = Path(__file__).resolve().parents[2]
    scratch = root / "build/ime-anchor-host"
    source = scratch / "src/app/androidrik/rikkahub/ui/pages/chat"
    source.mkdir(parents=True, exist_ok=True)
    for name in ("AnchorReplyStartEffectTest.kt", "ImeReplyAnchorTest.kt", "ImeChatPageDeviceAcceptanceTest.kt"):
        shutil.copyfile(root / "app/src/androidTest/java/app/androidrik/rikkahub/ui/pages/chat" / name, source / name)
    manifest = (root / "app/src/debug/AndroidManifest.xml").read_text(encoding="utf-8")
    manifest = manifest.replace("</manifest>", '''
    <instrumentation android:name="androidx.test.runner.AndroidJUnitRunner"
        android:targetPackage="app.androidrik.rikkahub.nativeverification.debug" />
</manifest>''')
    (scratch / "AndroidManifest.xml").write_text(manifest, encoding="utf-8")
    init = r'''
gradle.beforeProject { project ->
    if (project.name == 'app') {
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
'''.replace("@SOURCE@", (scratch / "src").as_posix()).replace("@MANIFEST@", (scratch / "AndroidManifest.xml").as_posix())
    script = scratch / "host.init.gradle"
    script.write_text(init, encoding="utf-8")
    subprocess.run([
        str(root / "gradlew.bat"), ":app:assembleDebug", "-PnativeIsolatedTests=true",
        "--init-script", str(script), "--no-configuration-cache", "--offline",
        "--max-workers=2", "--console=plain",
    ], cwd=root, check=True)


if __name__ == "__main__":
    main()
