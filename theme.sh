#!/bin/sh
# 在 E 版（深色减法）与 A 版（明色极简）之间切换 src/ 的绘图代码。
#
# 为什么需要这个脚本：两版的差别横跨 Theme / BoardPanel / SnakeGame 三个文件
# （A 版连 FlatLaf 的深浅都要换），手动逐个复制容易漏。用 `./run.sh` 前先切一次即可。
set -e

name="$1"
case "$name" in
  e-minimal|a-paper) ;;
  *)
    echo "用法: $0 <e-minimal|a-paper>" >&2
    echo "  e-minimal  深色底，删掉发光/渐变/暗角/网格/涟漪" >&2
    echo "  a-paper    暖白纸面，墨色胶囊蛇 + 赤陶圆食物" >&2
    exit 1
    ;;
esac

dir="versions/$name"
if [ ! -d "$dir" ]; then
  echo "错误: 找不到 $dir" >&2
  exit 1
fi

cp "$dir"/*.java src/
echo "已切换到 $name。执行 ./run.sh 启动，或 ./run.sh --test 跑自测。"
