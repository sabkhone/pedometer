#!/bin/bash
set -e
cd "$(dirname "$0")/.."
export JAVA_HOME=$HOME/workspace/tools/jdk17
export PATH=$JAVA_HOME/bin:$PATH
mkdir -p build/test-classes
# pure-logic classes only (GoogleAuth needs android.jar for compile)
javac -encoding UTF-8 -cp $HOME/workspace/tools/android-sdk/platforms/android-34/android.jar \
  -d build/test-classes \
  app/src/main/java/ir/sabkhone/pedometer/Profile.java \
  app/src/main/java/ir/sabkhone/pedometer/StepDetector.java \
  app/src/main/java/ir/sabkhone/pedometer/Stats.java \
  app/src/main/java/ir/sabkhone/pedometer/Backup.java \
  app/src/main/java/ir/sabkhone/pedometer/Fa.java \
  app/src/main/java/ir/sabkhone/pedometer/UpdateChecker.java \
  app/src/main/java/ir/sabkhone/pedometer/GoogleAuth.java \
  app/src/main/java/ir/sabkhone/pedometer/Quotes.java \
  app/src/main/java/ir/sabkhone/pedometer/Themes.java \
  app/src/main/java/ir/sabkhone/pedometer/FontSize.java \
  app/src/main/java/ir/sabkhone/pedometer/Features.java \
  app/src/main/java/ir/sabkhone/pedometer/Plan.java \
  app/src/main/java/ir/sabkhone/pedometer/Route.java \
  app/src/main/java/ir/sabkhone/pedometer/Altitude.java \
  app/src/main/java/ir/sabkhone/pedometer/Privacy.java \
  app/src/main/java/ir/sabkhone/pedometer/Changelog.java \
  app/src/main/java/ir/sabkhone/pedometer/WidgetSync.java \
  app/src/main/java/ir/sabkhone/pedometer/CounterSession.java \
  app/src/main/java/ir/sabkhone/pedometer/Diagnostics.java \
  app/src/main/java/ir/sabkhone/pedometer/CrashLog.java \
  app/src/main/java/ir/sabkhone/pedometer/BugReport.java \
  app/src/main/java/ir/sabkhone/pedometer/Movement.java \
  app/src/main/java/ir/sabkhone/pedometer/Floral.java \
  app/src/main/java/ir/sabkhone/pedometer/Radio.java \
  app/src/main/java/ir/sabkhone/pedometer/Permissions.java \
  tests/TestMain.java
java -cp build/test-classes TestMain
