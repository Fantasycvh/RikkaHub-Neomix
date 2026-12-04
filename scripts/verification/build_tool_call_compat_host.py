"""Build production DSML and approval UI regressions into a dedicated Android host."""
from pathlib import Path
import os
import shutil
import subprocess

ROOT = Path(__file__).resolve().parents[2]
PACKAGE = 'app.androidrik.rikkahub.toolcompatverification.debug'

def main():
    scratch = ROOT / 'build/tool-call-compat/host'
    source = scratch / 'src'
    relative = Path('app/androidrik/rikkahub/data/ai/ToolCallCompatDeviceTest.kt')
    target = source / relative
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(ROOT / 'app/src/androidTest/java' / relative, target)
    shared = Path('app/androidrik/rikkahub/perf/BaselineTts.kt')
    (source / shared).parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(ROOT / 'app/src/androidTest/java' / shared, source / shared)
    manifest = (ROOT / 'app/src/debug/AndroidManifest.xml').read_text(encoding='utf-8')
    manifest = manifest.replace('</manifest>', f'<instrumentation android:name="androidx.test.runner.AndroidJUnitRunner" android:targetPackage="{PACKAGE}" />\n</manifest>')
    (scratch / 'AndroidManifest.xml').write_text(manifest, encoding='utf-8')
    init = '''
gradle.beforeProject { project ->
    if (project.name == 'app') {
        project.plugins.withId('com.android.application') {
            project.androidComponents.finalizeDsl { dsl ->
                dsl.defaultConfig.applicationId = 'app.androidrik.rikkahub.toolcompatverification'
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
'''.replace('@SOURCE@', source.as_posix()).replace('@MANIFEST@', (scratch / 'AndroidManifest.xml').as_posix())
    script = scratch / 'host.init.gradle'
    script.write_text(init, encoding='utf-8')
    env = os.environ.copy()
    env.setdefault('GRADLE_USER_HOME', 'F:/build/gradle-home')
    with (scratch / 'build.log').open('w', encoding='utf-8') as log:
        result = subprocess.run([str(ROOT / 'gradlew.bat'), ':app:assembleDebug', '--init-script', str(script),
            '--no-configuration-cache', '--offline', '--max-workers=2', '--console=plain'], cwd=ROOT, env=env, stdout=log, stderr=subprocess.STDOUT)
    print((scratch / 'build.log').read_text(encoding='utf-8', errors='replace')[-7000:])
    raise SystemExit(result.returncode)

if __name__ == '__main__':
    main()
