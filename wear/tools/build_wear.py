#!/usr/bin/env python3
"""Manual Wear OS APK build (no Gradle), mirroring tools/build_apk.py.
Output: wear/pedometer-wear-0.1.0-experimental.apk (gitignored)."""
import os, shutil, subprocess, sys, zipfile

HOME = os.path.expanduser('~')
PROJ = f'{HOME}/workspace/projects/pedometer'
WEAR = f'{PROJ}/wear'
SDK = f'{HOME}/workspace/tools/android-sdk'
BT = f'{SDK}/build-tools/34.0.0'
ANDROID_JAR = f'{SDK}/platforms/android-34/android.jar'
JAVA_HOME = f'{HOME}/workspace/tools/jdk17'
BUILD = f'{WEAR}/build'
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

run([f'{BT}/aapt2', 'compile', '--dir', f'{WEAR}/src/main/res',
     '-o', f'{BUILD}/compiled/res.zip'])
run([f'{BT}/aapt2', 'link', '-o', f'{BUILD}/unsigned.apk',
     '-I', ANDROID_JAR,
     '--manifest', f'{WEAR}/src/main/AndroidManifest.xml',
     '--java', f'{BUILD}/gen',
     f'{BUILD}/compiled/res.zip'])

srcs = []
for root, _, files in os.walk(f'{WEAR}/src/main/java'):
    srcs += [os.path.join(root, f) for f in files if f.endswith('.java')]
for root, _, files in os.walk(f'{BUILD}/gen'):
    srcs += [os.path.join(root, f) for f in files if f.endswith('.java')]
run([f'{JAVA_HOME}/bin/javac', '-encoding', 'UTF-8', '-source', '8', '-target', '8',
     '-cp', ANDROID_JAR, '-d', f'{BUILD}/classes'] + srcs)

classes = []
for root, _, files in os.walk(f'{BUILD}/classes'):
    classes += [os.path.join(root, f) for f in files if f.endswith('.class')]
run([f'{BT}/d8', '--lib', ANDROID_JAR, '--min-api', '30',
     '--output', f'{BUILD}/dex'] + classes)

with zipfile.ZipFile(f'{BUILD}/unsigned.apk', 'a', zipfile.ZIP_DEFLATED) as z:
    z.write(f'{BUILD}/dex/classes.dex', 'classes.dex')

run([f'{BT}/zipalign', '-f', '4', f'{BUILD}/unsigned.apk', f'{BUILD}/aligned.apk'])

ks = f'{PROJ}/build/debug.keystore'
if not os.path.exists(ks):
    sys.exit('phone debug keystore missing; build phone app first')
out = f'{WEAR}/pedometer-wear-0.1.0-experimental.apk'
run([f'{BT}/apksigner', 'sign', '--ks', ks, '--ks-pass', 'pass:android',
     '--key-pass', 'pass:android', '--out', out, f'{BUILD}/aligned.apk'])
run([f'{BT}/apksigner', 'verify', '--verbose', out])
r = run([f'{BT}/aapt', 'dump', 'badging', out])
print(r.stdout.splitlines()[0] if r.stdout else '')
print(f'APK: {out} ({os.path.getsize(out)} bytes)')
