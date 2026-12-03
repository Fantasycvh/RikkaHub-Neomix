from pathlib import Path
import subprocess
root=Path(__file__).resolve().parents[3];base=root/'build/group-linux-probe';base.mkdir(parents=True,exist_ok=True)
import json, hashlib
source=Path(__file__).resolve().parent
lock=json.loads((source/'sources.lock.json').read_text(encoding='utf-8'))
for name,record in lock['outputs'].items():
 data=(base/'assets/linux-probe'/name).read_bytes()
 if len(data)!=record['bytes'] or hashlib.sha256(data).hexdigest()!=record['sha256']:
  raise RuntimeError('Run prepare.py to regenerate verified prototype assets: '+name)
import shutil
for name in ['GroupLinuxPrototypeDeviceTest.kt','GroupLinuxPrototypeNetwork.kt']:
 target=base/'host-src/app/androidrik/rikkahub/ui/pages/chat'/name;target.parent.mkdir(parents=True,exist_ok=True)
 shutil.copyfile(root/'app/src/androidTest/java/app/androidrik/rikkahub/ui/pages/chat'/name,target)
manifest=(root/'app/src/debug/AndroidManifest.xml').read_text(encoding='utf-8').replace('</manifest>','<instrumentation android:name="androidx.test.runner.AndroidJUnitRunner" android:targetPackage="app.androidrik.rikkahub.nativeverification.debug" /></manifest>')
(base/'AndroidManifest.xml').write_text(manifest,encoding='utf-8')
script='''
gradle.beforeProject { project ->
 if(project.name == 'app') { project.plugins.withId('com.android.application') {
  project.android.sourceSets.getByName('debug').java.srcDir('@SRC@')
  project.android.sourceSets.getByName('debug').kotlin.srcDir('@SRC@')
  project.android.sourceSets.getByName('debug').assets.srcDir('@ASSETS@')
  project.android.sourceSets.getByName('debug').manifest.srcFile('@MANIFEST@')
  def catalog=project.extensions.getByType(org.gradle.api.artifacts.VersionCatalogsExtension).named('libs')
  ['androidx-junit','androidx-espresso-core','androidx-ui-test-junit4','androidx-room-testing'].each { alias -> project.dependencies.add('debugImplementation',catalog.findLibrary(alias).get()) }
 } }
}
'''.replace('@SRC@',(base/'host-src').as_posix()).replace('@ASSETS@',(base/'assets').as_posix()).replace('@MANIFEST@',(base/'AndroidManifest.xml').as_posix())
(base/'host.init.gradle').write_text(script,encoding='utf-8')
subprocess.run([str(root/'gradlew.bat'),':app:assembleDebug','-PnativeIsolatedTests=true','--init-script',str(base/'host.init.gradle'),'--no-configuration-cache','--offline','--max-workers=2','--console=plain'],cwd=root,check=True)
