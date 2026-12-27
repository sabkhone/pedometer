#!/usr/bin/env python3
"""Manual APK build (no Gradle): aapt2 -> javac -> d8 -> zipalign -> apksigner.
Uses the JDK/Android SDK already under ~/workspace/tools."""
import os, re, shutil, subprocess, sys, zipfile

HOME = os.path.expanduser('~')
PROJ = f'{HOME}/workspace/projects/pedometer'
SDK = f'{HOME}/workspace/tools/android-sdk'
BT = f'{SDK}/build-tools/34.0.0'
ANDROID_JAR = f'{SDK}/platforms/android-34/android.jar'
JAVA_HOME = f'{HOME}/workspace/tools/jdk17'
BUILD = f'{PROJ}/build'
ENV = dict(os.environ, JAVA_HOME=JAVA_HOME, PATH=f"{JAVA_HOME}/bin:" + os.environ['PATH'])

def run(cmd):
    print('+', ' '.join(cmd))
    r = subprocess.run(cmd, env=ENV, capture_output=True, text=True)
    if r.stdout: print(r.stdout[-2000:])
    if r.returncode != 0:
        print(r.stderr[-4000:]); sys.exit(f'FAILED rc={r.returncode}: {cmd[0]}')
    return r

for d in ['compiled', 'gen', 'classes', 'dex']:
    p = f'{BUILD}/{d}'
    if os.path.exists(p): shutil.rmtree(p)
    os.makedirs(p)

# resources
run([f'{BT}/aapt2', 'compile', '--dir', f'{PROJ}/app/src/main/res',
     '-o', f'{BUILD}/compiled/res.zip'])
link_cmd = [f'{BT}/aapt2', 'link', '-o', f'{BUILD}/unsigned.apk',
     '-I', ANDROID_JAR,
     '--manifest', f'{PROJ}/app/src/main/AndroidManifest.xml',
     '--java', f'{BUILD}/gen']
assets_dir = f'{PROJ}/app/src/main/assets'
if os.path.isdir(assets_dir):
    link_cmd += ['-A', assets_dir]
link_cmd.append(f'{BUILD}/compiled/res.zip')
run(link_cmd)

# java sources
srcs = []
for root, _, files in os.walk(f'{PROJ}/app/src/main/java'):
    srcs += [os.path.join(root, f) for f in files if f.endswith('.java')]
for root, _, files in os.walk(f'{BUILD}/gen'):
    srcs += [os.path.join(root, f) for f in files if f.endswith('.java')]
run([f'{JAVA_HOME}/bin/javac', '-encoding', 'UTF-8', '-source', '8', '-target', '8',
     '-cp', ANDROID_JAR, '-d', f'{BUILD}/classes'] + srcs)

# dex
classes = []
for root, _, files in os.walk(f'{BUILD}/classes'):
    classes += [os.path.join(root, f) for f in files if f.endswith('.class')]
run([f'{BT}/d8', '--lib', ANDROID_JAR, '--min-api', '24',
     '--output', f'{BUILD}/dex'] + classes)

# add dex to apk
with zipfile.ZipFile(f'{BUILD}/unsigned.apk', 'a', zipfile.ZIP_DEFLATED) as z:
    z.write(f'{BUILD}/dex/classes.dex', 'classes.dex')

run([f'{BT}/zipalign', '-f', '4', f'{BUILD}/unsigned.apk', f'{BUILD}/aligned.apk'])

# debug keystore (generated once, local only)
ks = f'{BUILD}/debug.keystore'
if not os.path.exists(ks):
    run([f'{JAVA_HOME}/bin/keytool', '-genkeypair', '-keystore', ks,
         '-storepass', 'android', '-keypass', 'android', '-alias', 'androiddebugkey',
         '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000',
         '-dname', 'CN=Android Debug,O=sabkhone,C=IR'])

manifest = open(f'{PROJ}/app/src/main/AndroidManifest.xml').read()
version = re.search(r'android:versionName="([^"]+)"', manifest).group(1)
out = f'{PROJ}/pedometer-{version}-debug.apk'
run([f'{BT}/apksigner', 'sign', '--ks', ks, '--ks-pass', 'pass:android',
     '--key-pass', 'pass:android', '--out', out, f'{BUILD}/aligned.apk'])
run([f'{BT}/apksigner', 'verify', '--verbose', out])
r = run([f'{BT}/aapt', 'dump', 'badging', out])
print(r.stdout.splitlines()[0] if r.stdout else '')
print(f'APK: {out} ({os.path.getsize(out)} bytes)')
