#!/usr/bin/env bash
# 贪吃蛇：编译 + 自测 + 启动。
#
# 用法:
#   ./run.sh            编译并启动游戏
#   ./run.sh --test     只跑无头自测（模型规则 + 波形不变量）
#   ./run.sh --build    只编译
#   ./run.sh --mute     启动时静音
#   ./run.sh --help
#
# 依赖: JDK 17+。FlatLaf 首次运行会自动下载（约 900KB，Apache-2.0）。

set -euo pipefail

cd "$(dirname "$0")"
APP_DIR="$(pwd)"

FLATLAF_VER="3.5.4"
FLATLAF_JAR="lib/flatlaf-${FLATLAF_VER}.jar"
FLATLAF_URL="https://repo1.maven.org/maven2/com/formdev/flatlaf/${FLATLAF_VER}/flatlaf-${FLATLAF_VER}.jar"

MODE="run"
JAVA_ARGS=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    --test)  MODE="test"; shift ;;
    --build) MODE="build"; shift ;;
    --mute)  JAVA_ARGS+=("-Dsnake.mute=true"); shift ;;
    -h|--help) sed -n '2,11p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "未知参数: $1（试试 --help）" >&2; exit 1 ;;
  esac
done

# ------------------------------------------------------------------ JDK 检查
if ! command -v javac >/dev/null 2>&1; then
  echo "错误: 未找到 javac，请先安装 JDK 17 或更高版本。" >&2
  echo "  macOS : brew install openjdk" >&2
  echo "  Ubuntu: sudo apt install openjdk-17-jdk" >&2
  exit 1
fi

JAVA_MAJOR="$(javac -version 2>&1 | sed -E 's/^javac ([0-9]+).*/\1/')"
if [ -n "$JAVA_MAJOR" ] && [ "$JAVA_MAJOR" -lt 17 ] 2>/dev/null; then
  echo "错误: 需要 JDK 17+，当前为 $JAVA_MAJOR。" >&2
  exit 1
fi

# FlatLaf 会加载本地库来优化绘制。JDK 24 起这类调用默认打警告，未来版本会拒绝，
# 所以在新 JDK 上显式放行。该参数在 17~23 上不存在，加了会报错，故按版本判断。
if [ -n "$JAVA_MAJOR" ] && [ "$JAVA_MAJOR" -ge 24 ] 2>/dev/null; then
  JAVA_ARGS+=("--enable-native-access=ALL-UNNAMED")
fi

# ------------------------------------------------------------ 依赖：FlatLaf
# 已存在则跳过；下载后做 SHA1 校验，防止半截文件或中间人篡改导致
# 一个莫名其妙的 NoClassDefFoundError。
if [[ ! -f "$FLATLAF_JAR" ]]; then
  mkdir -p lib
  echo "首次运行，下载 FlatLaf ${FLATLAF_VER} ..."
  if ! curl -fL --retry 3 --retry-delay 2 -o "$FLATLAF_JAR" "$FLATLAF_URL"; then
    echo "错误: FlatLaf 下载失败。请检查网络，或手动下载后放到 $FLATLAF_JAR" >&2
    echo "  $FLATLAF_URL" >&2
    rm -f "$FLATLAF_JAR"
    exit 1
  fi
fi

if [[ ! -f "$FLATLAF_JAR.sha1" ]]; then
  curl -fsSL --max-time 20 -o "$FLATLAF_JAR.sha1" "$FLATLAF_URL.sha1" 2>/dev/null || true
fi

if [[ -s "$FLATLAF_JAR.sha1" ]]; then
  WANT="$(tr -d '\r\n' < "$FLATLAF_JAR.sha1")"
  GOT="$(shasum -a 1 "$FLATLAF_JAR" | awk '{print $1}')"
  if [[ "$WANT" != "$GOT" ]]; then
    echo "错误: FlatLaf 校验失败（文件可能损坏或被篡改）" >&2
    echo "  期望 $WANT" >&2
    echo "  实际 $GOT" >&2
    echo "  请删除 $FLATLAF_JAR 后重试。" >&2
    exit 1
  fi
  echo "FlatLaf : 校验通过 (${FLATLAF_VER})"
else
  echo "FlatLaf : 已存在（未取到官方 SHA1，跳过校验）"
fi

CP="out:$FLATLAF_JAR"

# -------------------------------------------------------------------- 编译
# --release 17：源码只用到 17 的语言特性；用 17 目标也能在老 JDK 上跑，
# 并避免高版本 javac 默认产出的 class 版本过高。
need_build=0
if [[ ! -d out || -z "$(ls -A out 2>/dev/null)" ]]; then
  need_build=1
elif [[ -n "$(find src -name '*.java' -newer out -print -quit 2>/dev/null)" ]]; then
  need_build=1
fi

if [[ "$need_build" -eq 1 ]]; then
  echo "编译中 (--release 17)..."
  rm -rf out
  mkdir -p out
  javac --release 17 -encoding UTF-8 -Xlint:-options \
        -cp "$FLATLAF_JAR" \
        -d out src/*.java
  echo "编译完成: $(find out -name '*.class' | wc -l | tr -d ' ') 个 class"
fi

case "$MODE" in
  build)
    exit 0
    ;;
  test)
    # 自测不加载 FlatLaf（SnakeSelfTest 不引用 UI 类），但 classpath 一并带上无妨
    exec java -cp "$CP" ${JAVA_ARGS[@]+"${JAVA_ARGS[@]}"} SnakeSelfTest
    ;;
  run)
    # 最高分文件落在项目目录下，换机器/换目录不会互相污染
    exec java -cp "$CP" \
         ${JAVA_ARGS[@]+"${JAVA_ARGS[@]}"} \
         -Dsnake.home="$APP_DIR" \
         SnakeGame
    ;;
esac
