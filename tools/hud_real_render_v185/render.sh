#!/bin/bash
# v1.8.5 — 실제 HudView.onDraw 코드를 JVM 소프트웨어 Canvas 스텁으로 래스터화해 PNG 추출
# (실기기 adb 연결 0대 — 안경 실기기가 아니라 HudView.onDraw 가 그린 픽셀을 PNG 로 확인)
set -e
cd "$(dirname "$0")/../.." || exit 1
OUT=/workspace/tmp/v185_hud_render
mkdir -p "$OUT/out"
GC=/workspace/toolchain/gradle-home/caches/modules-2/files-2.1
KC=$GC/org.jetbrains.kotlin/kotlin-compiler-embeddable/2.1.0/988bf980588bbbcfa1ba19c1ffd7aa869b335a31/kotlin-compiler-embeddable-2.1.0.jar
STDLIB=$GC/org.jetbrains.kotlin/kotlin-stdlib/2.1.0/85f8b81009cda5890e54ba67d64b5e599c645020/kotlin-stdlib-2.1.0.jar
SCRIPT=$GC/org.jetbrains.kotlin/kotlin-script-runtime/2.1.0/5909da8c57b75a117714ab0e348c86101b7a3284/kotlin-script-runtime-2.1.0.jar
TROVE=$GC/org.jetbrains.intellij.deps/trove4j/1.0.20200330/3afb14d5f9ceb459d724e907a21145e8ff394f02/trove4j-1.0.20200330.jar
ANNOT=$GC/org.jetbrains/annotations/13.0/919f0dfe192fb4e063e7dacadee7f8bb9a2672a9/annotations-13.0.jar
CORO=$GC/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/1.8.1/bb0e192bd7c2b6b8217440d36e9758e377e450/kotlinx-coroutines-core-jvm-1.8.1.jar
REFLECT=$GC/org.jetbrains.kotlin/kotlin-reflect/2.0.20/580c610641d75b6448825cbe455a1ded220e148b/kotlin-reflect-2.0.20.jar
/workspace/toolchain/jdk17/bin/java -cp "$KC:$STDLIB:$SCRIPT:$TROVE:$ANNOT:$CORO:$REFLECT" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -no-stdlib -no-reflect -jvm-target 17 -classpath "$STDLIB:$ANNOT" -d "$OUT/out" \
  $(find shared/src/main/java -name "*.kt") \
  glasses/src/main/java/com/balni/translator/glasses/HudState.kt \
  glasses/src/main/java/com/balni/translator/glasses/HudView.kt \
  $(find tools/hud_real_render_v185/src -name "*.kt")
/workspace/toolchain/jdk17/bin/java -Djava.awt.headless=true -cp "$OUT/out:$STDLIB" HarnessKt
