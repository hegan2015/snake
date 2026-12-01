#!/bin/sh
# 在 E 版（深色减法）与 A 版（明色极简）之间切换 src/ 的绘图代码。
#
# 为什么需要这个脚本：两版的差别横跨 Theme / BoardPanel / SnakeGame 三个文件
# （A 版连 FlatLaf 的深浅都要换），手动逐个复制容易漏。用 `./run.sh` 前先切一次即可。
#
# 注意：versions/ 是素材接入之前的快照，与 src/ 已经分叉。脚本会先检测，
# 若覆盖会丢失 src/ 的已有功能则拒绝执行；确认要回退时用 --force。
set -e

name="$1"
case "$name" in
  e-minimal|a-paper) ;;
  *)
    echo "用法: $0 <e-minimal|a-paper> [--force]" >&2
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

force=0
if [ "$2" = "--force" ]; then
  force=1
fi

# --------------------------------------------------------------- 分叉防护
# versions/ 下是素材接入之前的快照，src/ 后来新增了位图渲染（SpriteSheet）
# 和皮肤下拉框（styleBox），这两样快照里都没有。
#
# 直接 cp 的后果：画面悄悄退回纯矢量、皮肤下拉框消失，脚本却只说"已切换"。
# 这种"没有报错的功能丢失"最难排查，所以覆盖前先做特性检测，缺了就拒绝。
MARKERS="SpriteSheet styleBox"
conflict=0
for f in "$dir"/*.java; do
  base=${f##*/}
  target="src/$base"
  [ -f "$target" ] || continue
  for mark in $MARKERS; do
    if grep -q "$mark" "$target" 2>/dev/null && ! grep -q "$mark" "$f" 2>/dev/null; then
      echo "  冲突: src/$base 含 $mark，但 versions/$name/$base 没有" >&2
      conflict=1
    fi
  done
done

if [ "$conflict" -eq 1 ] && [ "$force" -eq 0 ]; then
  echo "错误: 覆盖会丢失 src/ 已有功能，已中止。" >&2
  echo "versions/$name 是素材接入之前的旧快照，已与 src/ 分叉。" >&2
  echo "如需强行回退，加 --force（会覆盖 src/，不可撤销）。" >&2
  exit 1
fi

cp "$dir"/*.java src/
if [ "$force" -eq 1 ]; then
  echo "警告: 已强制覆盖 src/，部分功能可能已回退。" >&2
fi
echo "已切换到 $name。执行 ./run.sh 启动，或 ./run.sh --test 跑自检。"
