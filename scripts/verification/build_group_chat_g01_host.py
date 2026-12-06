"""Build G01 device tests into the isolated real-Application debug host only."""
from pathlib import Path
import shutil
import subprocess


def build_host(suite, tests, application_entries="", extra_dependencies=(), extra_assets=(), offline=True):
    root = Path(__file__).resolve().parents[2]
    scratch = root / "build" / suite / "host"
    source = scratch / "src"
    source.mkdir(parents=True, exist_ok=True)
    # Group device suites use the same navigation helper as the normal androidTest build.
    for relative in dict.fromkeys((*tests, "ui/pages/chat/GroupConfigTestActions.kt")):
        relative = Path("app/androidrik/rikkahub") / relative
        target = source / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(root / "app/src/androidTest/java" / relative, target)
    manifest = (root / "app/src/debug/AndroidManifest.xml").read_text(encoding="utf-8")
    manifest = manifest.replace("</application>", application_entries + "\n</application>")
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
            project.android.sourceSets.getByName('debug').assets.srcDir('@SCHEMAS@')
            project.android.sourceSets.getByName('debug').manifest.srcFile('@MANIFEST@')
            @EXTRA@
            def catalog = project.extensions.getByType(org.gradle.api.artifacts.VersionCatalogsExtension).named('libs')
            ['androidx-junit', 'androidx-espresso-core', 'androidx-ui-test-junit4', 'androidx-room-testing'].each { alias ->
                project.dependencies.add('debugImplementation', catalog.findLibrary(alias).get())
            }
        }
    }
}
'''.replace("@SOURCE@", source.as_posix()).replace("@SCHEMAS@", (root / "app/schemas").as_posix()).replace("@MANIFEST@", (scratch / "AndroidManifest.xml").as_posix())
    additions = [f"project.dependencies.add('debugImplementation', '{dependency}')" for dependency in extra_dependencies]
    additions += [f"project.android.sourceSets.getByName('debug').assets.srcDir('{Path(path).as_posix()}')" for path in extra_assets]
    init = init.replace("@EXTRA@", "\n".join(additions))
    script = scratch / "host.init.gradle"
    script.write_text(init, encoding="utf-8")
    subprocess.run([str(root / "gradlew.bat"), ":app:assembleDebug", "-PnativeIsolatedTests=true",
                    "--init-script", str(script), "--no-configuration-cache", *(["--offline"] if offline else []),
                    "--max-workers=2", "--console=plain"], cwd=root, check=True)


def main():
    build_host("group-chat-g01", (
        "ui/pages/chat/GroupChatLifecycleDeviceTest.kt",
        "ui/pages/chat/CompanionNextStepsVerificationTest.kt",
        "data/db/migrations/Migration_86_87_Test.kt",
    ))


if __name__ == "__main__":
    main()
