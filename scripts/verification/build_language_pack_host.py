"""Build a dedicated, same-package instrumentation host for language-pack device acceptance."""
from pathlib import Path
import os
import subprocess

ROOT = Path(__file__).resolve().parents[2]
SCRATCH = ROOT / "build/language-pack-acceptance"
PACKAGE = "app.androidrik.rikkahub.languageverification.debug"


def main():
    SCRATCH.mkdir(parents=True, exist_ok=True)
    source = SCRATCH / "src/app/androidrik/rikkahub/data/i18n"
    source.mkdir(parents=True, exist_ok=True)
    for test in sorted((ROOT / "scripts/verification").glob("LanguagePack*AcceptanceTest.kt")):
        (source / test.name).write_bytes(test.read_bytes())
    manifest = (ROOT / "app/src/debug/AndroidManifest.xml").read_text(encoding="utf-8")
    manifest = manifest.replace("</application>", '''
      <activity android:name="app.androidrik.rikkahub.data.i18n.LanguagePackAcceptanceActivity"
          android:configChanges="keyboardHidden|orientation|screenSize"
          android:exported="true" android:theme="@android:style/Theme.Material.Light.NoActionBar" />
      <service android:name="app.androidrik.rikkahub.data.i18n.LanguagePackAcceptanceService" android:exported="false" />
    </application>''')
    manifest = manifest.replace("</manifest>", f'''
      <instrumentation android:name="androidx.test.runner.AndroidJUnitRunner" android:targetPackage="{PACKAGE}" />
    </manifest>''')
    (SCRATCH / "AndroidManifest.xml").write_text(manifest, encoding="utf-8")
    init = '''
gradle.beforeProject { project ->
    if (project.name == 'app') {
        project.plugins.withId('com.android.application') {
            project.androidComponents.finalizeDsl { dsl ->
                dsl.defaultConfig.applicationId = 'app.androidrik.rikkahub.languageverification'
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
'''.replace("@SOURCE@", (SCRATCH / "src").as_posix()).replace("@MANIFEST@", (SCRATCH / "AndroidManifest.xml").as_posix())
    script = SCRATCH / "host.init.gradle"
    script.write_text(init, encoding="utf-8")
    env = os.environ.copy()
    env.setdefault("GRADLE_USER_HOME", "F:/build/gradle-home")
    with (SCRATCH / "build.log").open("w", encoding="utf-8") as log:
        result = subprocess.run([str(ROOT / "gradlew.bat"), ":app:assembleDebug", "--init-script", str(script),
                                 "--no-configuration-cache", "--offline", "--max-workers=2", "--console=plain"],
                                cwd=ROOT, env=env, stdout=log, stderr=subprocess.STDOUT)
    print((SCRATCH / "build.log").read_text(encoding="utf-8", errors="replace")[-14000:])
    raise SystemExit(result.returncode)


if __name__ == "__main__":
    main()
