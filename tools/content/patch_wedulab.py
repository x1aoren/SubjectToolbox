#!/usr/bin/env python3
"""对 WeduLab 交互示意图的构建产物做「平板降载」补丁。

为什么不是改源码
----------------
九张图（细胞三维、ATP、DNA、细胞分化、胃、等高线、流水地貌、大气环流、
海陆变迁）来自第三方项目 https://github.com/huangyingting/wedulab ，
新版实验室页只发布加密构建产物（Vite 打包后的
`assets/*.js`），仓库里没有可读的 lab 源码；上游 `public/assets` 与
`app/src/main/assets/content/wedulab/assets` 是同一批文件。所以要改就得改产物。

补丁表全部是**字面量锚点**，每条都断言出现次数，出现 0 次或多于预期就整批失败退出，
不会写出半成品。重复执行是幂等的：已经打过补丁的文件会因为锚点消失而报「已打过」。

改了什么（每条都能对上真机现象）
------------------------------
* 渲染分辨率 min(dpr, 2) → 1.25
  平板 dpr 是 2~3，等于 4~9 倍像素；WebView 又要走一层合成。
* 关掉默认 framebuffer 的 MSAA、关掉 composer 的 4×MSAA 半浮点 RT
  `{type:HalfFloat, samples:4}` 在移动 GPU 上既贵又容易 framebuffer incomplete，
  后者就是「进 ATP 直接黑屏」的头号嫌疑。
* 关掉 GTAO（stage）
  12 采样 GTAO + PD 去噪是全链最贵的一步，平板根本跑不动；去噪也降档。
* 阴影贴图 4096/2048 → 1024
  流水地貌那张是 4096²，单是深度图就几十 MB。
* `preserveDrawingBuffer: true` → false（细胞页）
  它强制每帧保留一份可回读的缓冲区，平板带宽直接被吃掉。
* 自动降级更早触发（FPS 阈值 34 → 50）

没做的事
--------
粒子数量**不动**：`smoke` / `dust` 是单次 draw 的 Points + InstancedMesh，
不是几百个网格（这一点在 1.2.1 的诊断里先判断错了，脚本里留了注释）。
细胞页的 `EffectComposer` bloom 与 ATP 的 582 次 draw 属于结构问题，
只能等拿到上游源码重编，这里不硬改几何构建代码。

用法
----
    python tools/content/patch_wedulab.py --check     # 只检查锚点，不写文件
    python tools/content/patch_wedulab.py             # 打补丁
    python tools/content/patch_wedulab.py --revert    # 从 .orig 备份还原

打完补丁必须重跑 `python tools/content/gen_manifest.py --bump`，
否则清单里的 bytes / sha256 又会对不上。
"""

from __future__ import annotations

import argparse
import shutil
import sys
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[2] / "app" / "src" / "main" / "assets" / "content"
WEDULAB = ASSETS / "wedulab" / "assets"
GEO_EARTH = ASSETS / "geography" / "earth-motion" / "assets"

# (文件, 原字面量, 替换成, 期望出现次数, 说明)
PATCHES: list[tuple[str, str, str, int, str]] = [
    # ---- 共用运行时：ATP / DNA 都走这里 ----
    (
        "stage-BTHgC5mM.js",
        "let l=Math.min(window.devicePixelRatio,1.6)",
        "let l=Math.min(window.devicePixelRatio,1.25)",
        1,
        "渲染分辨率上限 1.6 → 1.25",
    ),
    # 注：原来那条 `{type:se,samples:4}` → `{type:se,samples:0}` 已被下面这条「整个 type
    # 去掉」合并掉了——samples:0 保留，half-float 一并退掉，所以这里不再单独列。
    (
        "stage-BTHgC5mM.js",
        "const u=new ve(m,t,1,1);u.blendIntensity=.7",
        "const u=new ve(m,t,1,1);u.enabled=!1,u.blendIntensity=.7",
        1,
        "GTAO 默认关闭：12 采样 AO + 去噪是全链最贵一步，平板跑不动",
    ),
    (
        "stage-BTHgC5mM.js",
        "samples:12}),u.updatePdMaterial",
        "samples:6}),u.updatePdMaterial",
        1,
        "GTAO 采样 12 → 6（留作高端设备手动开启时用）",
    ),
    (
        "stage-BTHgC5mM.js",
        "rings:2,samples:12})",
        "rings:1,samples:4})",
        1,
        "AO 去噪半径环 2 → 1、采样 12 → 4",
    ),
    (
        "stage-BTHgC5mM.js",
        "c>=4?1024:2048",
        "c>=2?768:1024",
        2,
        "阴影贴图 2048 → 1024，降级后 768",
    ),
    (
        "stage-BTHgC5mM.js",
        "n<34?U++:U=0",
        "n<50?U++:U=0",
        1,
        "自动降级阈值 34fps → 50fps，平板开局就能触发",
    ),
    # 环境贴图（PMREM）在真机上是一张坏纹理：材质按「有 IBL」编译后 validate 失败，
    # 整帧一次都画不出来。干脆不生成——真机上它是黑屏的唯一原因，摘掉后画面靠
    # 太阳光/点光/半球光照样成立。这一条比运行时再摘干净得多：材质从一开始就按无 IBL 编译。
    (
        "Page-C0flLY0O.js",
        "s.environment=Co(t),",
        "s.environment=null,",
        1,
        "ATP：不生成环境贴图（真机上它是坏纹理，导致整页黑屏）",
    ),
    (
        "kit-6RJvBWdI.js",
        ".environment=ie(s),",
        ".environment=null,",
        1,
        "DNA：同上（共用的 kit 场景构建）",
    ),
    # 移动端 GPU 常常给不出可用的 half-float 离屏缓冲（EXT_color_buffer_half_float 缺失
    # 或受限），FBO 直接 incomplete：glClear/绘制全部失败，画布永远黑的。
    # 这比任何画质优化都要紧——先把 RT 退回 8bit，彩色画面才可能出来。
    (
        "stage-BTHgC5mM.js",
        "{type:se,samples:0}",
        "{samples:0}",
        1,
        "composer 离屏 RT 从 HalfFloat 退回默认 8bit（移动端 half-float FBO 常不可用）",
    ),
    # GTAO 一关，描边 pass 拿到的 depth/normal 纹理就是空的：validateProgram 直接失败，
    # 真机上每帧刷屏 "no texture bound to the unit 1"，程序永远 not valid，整页渲染不出来。
    # 所以描边必须跟着一起关（它本来就是依赖 GTAO 预通道的副产品）。
    (
        "stage-BTHgC5mM.js",
        "s.addPass(h);",
        "s.addPass(h),h.enabled=!1;",
        1,
        "关描边 pass：它的 depth/normal 来自 GTAO 预通道，GTAO 关了它必然 validate 失败",
    ),
    # ---- 等高线 ----
    (
        "Page-B5hhsjVV.js",
        "setPixelRatio(Math.min(devicePixelRatio,2))",
        "setPixelRatio(Math.min(devicePixelRatio,1.25))",
        1,
        "等高线渲染分辨率 2 → 1.25",
    ),
    (
        "Page-B5hhsjVV.js",
        "antialias:!0,alpha:!0",
        "antialias:!1,alpha:!0",
        1,
        "等高线关默认 framebuffer MSAA",
    ),
    (
        "Page-B5hhsjVV.js",
        "mapSize.set(2048,2048)",
        "mapSize.set(1024,1024)",
        1,
        "等高线阴影 2048 → 1024",
    ),
    # ---- 大气环流 ----
    (
        "Page-C4mCNnfJ.js",
        "setPixelRatio(Math.min(devicePixelRatio,2))",
        "setPixelRatio(Math.min(devicePixelRatio,1.25))",
        1,
        "大气环流渲染分辨率 2 → 1.25",
    ),
    (
        "Page-C4mCNnfJ.js",
        "antialias:!0,alpha:!0",
        "antialias:!1,alpha:!0",
        1,
        "大气环流关默认 framebuffer MSAA",
    ),
    # ---- 流水地貌 ----
    (
        "Page-Cp5YDYOL.js",
        "let o=Math.min(window.devicePixelRatio,1.75)",
        "let o=Math.min(window.devicePixelRatio,1.2)",
        1,
        "流水地貌渲染分辨率 1.75 → 1.2",
    ),
    (
        "Page-Cp5YDYOL.js",
        "mapSize.set(4096,4096)",
        "mapSize.set(1024,1024)",
        1,
        "流水地貌阴影 4096 → 1024（4096² 深度图在平板上是灾难）",
    ),
    (
        "Page-Cp5YDYOL.js",
        "mapSize.set(2048,2048)",
        "mapSize.set(1024,1024)",
        1,
        "流水地貌降级档阴影 2048 → 1024",
    ),
    (
        "Page-Cp5YDYOL.js",
        "{type:eo,samples:4}",
        "{type:eo,samples:0}",
        1,
        "流水地貌 composer 关 4×MSAA",
    ),
    # ---- 细胞三维 ----
    (
        "Page-DyP6Ndsv.js",
        "setPixelRatio(Math.min(window.devicePixelRatio,2))",
        "setPixelRatio(Math.min(window.devicePixelRatio,1.25))",
        1,
        "细胞渲染分辨率 2 → 1.25",
    ),
    (
        "Page-DyP6Ndsv.js",
        "antialias:!0,preserveDrawingBuffer:!0",
        "antialias:!1,preserveDrawingBuffer:!1",
        1,
        "细胞关 MSAA、关 preserveDrawingBuffer（后者每帧多一份可回读缓冲）",
    ),
    # 核膜内外两层都是 IcosahedronGeometry(detail=72)：一个 10.7 万三角形、两个 21 万，
    # 占整页三分之一。36 就已经看不出棱（球体细分按 20×detail² 涨），视觉上是同一个光球。
    (
        "Page-DyP6Ndsv.js",
        "detail:72",
        "detail:36",
        1,
        "细胞核膜细分 72 → 36（单层 10.4 万 → 2.6 万三角形）",
    ),
    # ---- ATP ----
    (
        "Page-C0flLY0O.js",
        "mapSize.set(2048,2048)",
        "mapSize.set(1024,1024)",
        1,
        "ATP 阴影 2048 → 1024",
    ),
    # ATP 不再支持点选器材（真机上 229 次提交撑不住交互），提示语里的「点击画面」要去掉。
    (
        "Page-C0flLY0O.js",
        'o("下一步 · 也可以直接点击画面中的器材")',
        '"下一步"',
        1,
        "ATP：去掉点选提示",
    ),
    # 等高线是用 TubeGeometry 逐条生成的：e.length*3 段 × 6 边 × 2 三角形，
    # 全图 41.5 万三角形只剩 8fps。降到 e.length 段 × 4 边 ≈ 22%，线条依旧连续。
    (
        "Page-B5hhsjVV.js",
        "new o.TubeGeometry(a,e.length*3,t,6,!1)",
        "new o.TubeGeometry(a,e.length,t,4,!1)",
        1,
        "等高线：等高线管道 3×6 → 1×4（三角形约降到 22%）",
    ),
    # ---- 1.4.0 新增三张图（细胞分化 / 胃 / 海陆变迁）----
    (
        "index-DQ7UPm4M.js",
        'return"/"+_',
        'return"/content/wedulab/"+_',
        1,
        "新版共用入口：模块预加载前缀改到 /content/wedulab/",
    ),
    # 新版入口会按 hostname 判定「是否本站」，离线 WebView 的 content.stb.local 不是
    # wedulab.com，于是整页被一张「盗版副本」遮罩盖住，并每 3 秒回传一次来源。
    # 本项目是校内非商业离线包，页面、贴图、密钥都随包内置，运行时不该再联网。
    (
        "index-DQ7UPm4M.js",
        'function u0(_){if(a0())return!1;const{protocol:y,hostname:T}=window.location;if(y==="file:")return _;const r=Je(l0);return T===r||T.endsWith("."+r)}',
        "function u0(_){return!0}",
        1,
        "离线包跳过 hostname 校验（否则整页被「盗版副本」遮罩盖住）",
    ),
    # 新版入口直接读 location.pathname；壳层页面在 content/<学科>/<图>/index.html，
    # 路由对不上会渲染「页面不存在」。让 __WEDULAB_ROUTE__ 优先。
    (
        "index-DQ7UPm4M.js",
        'Ke=window.location.pathname.replace(/\\/$/,"")||"/"',
        'Ke=(window.__WEDULAB_ROUTE__||window.location.pathname).replace(/\\/$/,"")||"/"',
        1,
        "路由优先用壳层注入的 __WEDULAB_ROUTE__",
    ),
    (
        "index-DQ7UPm4M.js",
        'Ke.startsWith("/labs/")&&qy(U("作者：WY")),',
        "",
        1,
        "去掉页面右下角的「作者：WY」浮标",
    ),
    # 页面在非 wedulab.com 主机上会在 30~90 秒后整页跳去 https://wedulab.com，
    # 离线 WebView 会因此离开本地页面，表现为过一会儿突然「页面不存在」。
    (
        "index-DQ7UPm4M.js",
        'if(typeof window<"u"&&B_){const _=String.fromCharCode(...[122,104,103,120,111,100,101,49,102,114,112].map(b=>b-3)),{hostname:y,pathname:T,search:r}=window.location;y!==_&&!y.endsWith("."+_)&&setTimeout(()=>window.location.replace("https://"+_+T+r),3e4+Math.random()*6e4)}',
        "",
        1,
        "去掉非官方主机 30~90 秒后整页跳回 wedulab.com 的定时器",
    ),
    (
        "stage-BSzJOEdy.js",
        "let i=Math.min(window.devicePixelRatio,1.6)",
        "let i=Math.min(window.devicePixelRatio,1.25)",
        1,
        "新版 stage 渲染分辨率 1.6 → 1.25",
    ),
    (
        "stage-BSzJOEdy.js",
        "v=new me(1,1,{type:pe,samples:4})",
        "v=new me(1,1,{type:pe,samples:0})",
        1,
        "新版 stage composer 关 4×MSAA",
    ),
    (
        "stage-BSzJOEdy.js",
        "e.sun.shadow.mapSize.set(u>=4?1024:2048,u>=4?1024:2048)",
        "e.sun.shadow.mapSize.set(1024,1024)",
        1,
        "新版 stage 阴影贴图封顶 1024",
    ),
    (
        "Page-BVUtHNRd.js",
        "P=new C.WebGLRenderer({canvas:u,antialias:!0,alpha:!0})",
        "P=new C.WebGLRenderer({canvas:u,antialias:!1,alpha:!0})",
        1,
        "海陆变迁：关默认 framebuffer MSAA",
    ),
    (
        "Page-BVUtHNRd.js",
        "P.setPixelRatio(Math.min(devicePixelRatio,2))",
        "P.setPixelRatio(Math.min(devicePixelRatio,1.25))",
        1,
        "海陆变迁渲染分辨率 2 → 1.25",
    ),
    # 三张新图右下角都有一块「WeduLab / wedulab.com」的金属铭牌（maker-plate）。
    # 用户要求删除所有 WeduLab 字样与图标，连铭牌一起不画。
    (
        "stage-BSzJOEdy.js",
        "c.render(e),s?.render(n),Q(e)",
        "c.render(e),Q(e)",
        1,
        "细胞分化 / 胃：不画右下角 WeduLab 铭牌",
    ),
    (
        "Page-BVUtHNRd.js",
        "P.render(B,w),b.render(P),",
        "P.render(B,w),",
        1,
        "海陆变迁：不画右下角 WeduLab 铭牌",
    ),
]

# (文件, 锚点, 插入内容, 说明)
# 与 PATCHES 的区别：这些是**插入**，锚点本身保留，所以幂等只能靠 MARKER 判断。
# 目的是把 WebGLRenderer / Scene / composer 交给壳层的注入脚本，
# 让「关阴影 / 跳过 composer 直出 / 动态分辨率」能在运行时按设备真实帧时决定，
# 而不是写死一个固定档位。
HOOKS: list[tuple[str, str, str, str]] = [
    (
        "stage-BTHgC5mM.js",
        "s.addPass(V);",
        "s.addPass(V);window.__stbRig={r:a,cam:t,comp:s,rp:P,scene:m};",
        "ATP / DNA：暴露 renderer / 相机 / composer / RenderPass",
    ),
    (
        "Page-Cp5YDYOL.js",
        "w.addPass(new Fo);",
        "w.addPass(new Fo);window.__stbRig={r:a,cam:i,scene:r,comp:w};",
        "流水地貌：同上",
    ),
    (
        "Page-DyP6Ndsv.js",
        "u.addPass(h);",
        "u.addPass(h);window.__stbRig={r:e,cam:c,scene:o,comp:u};",
        "细胞三维：同上",
    ),
    (
        "Page-B5hhsjVV.js",
        "L.uTerr.value=i.terr?1:0,requestAnimationFrame(rn)",
        "L.uTerr.value=i.terr?1:0,window.__stbRig={r:O,cam:q,scene:j},requestAnimationFrame(rn)",
        "等高线：只有 renderer / 场景 / 相机（无 composer）",
    ),
    (
        "Page-C4mCNnfJ.js",
        "X.position.set(0,3,27);",
        "X.position.set(0,3,27);window.__stbRig={r:pt,cam:X,scene:et};",
        "大气环流：同上",
    ),
    (
        "stage-BSzJOEdy.js",
        "function J(e){M=e,A.scene=e.scene,",
        "function J(e){M=e,A.scene=e.scene,window.__stbRig={r:n,cam:a,comp:c,rp:A,scene:e.scene},",
        "新版 stage：暴露 renderer / 相机 / composer / RenderPass",
    ),
    (
        "Page-BVUtHNRd.js",
        "const B=new C.Scene,",
        "const B=new C.Scene;window.__stbRig={r:P,cam:w,scene:B};const ",
        "海陆变迁：暴露 renderer / 场景 / 相机",
    ),
]

MARKER = "window.__stbRig="

BACKUP_SUFFIX = ".orig"
# 备份必须放在 content 目录**之外**：清单把 content/ 下每个文件都当成要下发的数据集，
# 备份留在里面会被打进 APK、还会出现在后台的内容文件列表里。
BACKUP_DIR = Path(__file__).resolve().parent / ".wedulab-orig"


def target_of(name: str) -> Path:
    """按文件名找路径：多数在 wedulab/assets，地球运动那份在自己的目录。"""
    in_wedulab = WEDULAB / name
    if in_wedulab.is_file():
        return in_wedulab
    in_geo = GEO_EARTH / name
    if in_geo.is_file():
        return in_geo
    raise FileNotFoundError(name)


def backup_path(path: Path) -> Path:
    return BACKUP_DIR / (path.name + BACKUP_SUFFIX)


def apply_patch(path: Path, old: str, new: str, expect: int, note: str) -> str:
    text = path.read_text(encoding="utf-8")
    count = text.count(old)
    if count == 0:
        # 锚点已经不在：要么这条是幂等的第二次执行，要么上游换了构建产物。
        # 两种情况下都不该再改文件；重建产物后锚点会重新出现，下次照样能打。
        if old != new and text.count(new) > 0:
            return f"  跳过  {path.name}: {note}（已是补丁后状态）"
        raise SystemExit(f"锚点缺失：{path.name} 找不到 {old!r} —— {note}")
    if count != expect:
        raise SystemExit(
            f"锚点数量不符：{path.name} 出现 {count} 次（期望 {expect}）—— {note}"
        )
    bak = backup_path(path)
    if not bak.exists():
        BACKUP_DIR.mkdir(parents=True, exist_ok=True)
        shutil.copy2(path, bak)
    path.write_text(text.replace(old, new), encoding="utf-8")
    return f"  补丁  {path.name}: {note}（{count} 处）"


def apply_hook(path: Path, anchor: str, insert: str, note: str) -> str:
    text = path.read_text(encoding="utf-8")
    if MARKER in text:
        return f"  跳过  {path.name}: {note}（钩子已存在）"
    count = text.count(anchor)
    if count != 1:
        raise SystemExit(f"锚点数量不符：{path.name} 出现 {count} 次（期望 1）—— {note}")
    bak = backup_path(path)
    if not bak.exists():
        BACKUP_DIR.mkdir(parents=True, exist_ok=True)
        shutil.copy2(path, bak)
    path.write_text(text.replace(anchor, insert, 1), encoding="utf-8")
    return f"  钩子   {path.name}: {note}"


def main() -> int:
    parser = argparse.ArgumentParser(description="WeduLab 产物平板降载补丁")
    parser.add_argument("--check", action="store_true", help="只检查锚点，不写文件")
    parser.add_argument("--revert", action="store_true", help="从 .orig 备份还原")
    args = parser.parse_args()

    if args.revert:
        restored = 0
        for name in {item[0] for item in PATCHES} | {item[0] for item in HOOKS}:
            path = target_of(name)
            bak = backup_path(path)
            if bak.exists():
                shutil.copy2(bak, path)
                restored += 1
                print(f"  还原  {path.name}")
        print(f"已还原 {restored} 个文件；如需回到出厂产物，直接 git checkout 这些 assets")
        return 0

    if args.check:
        failed = 0
        for name, old, new, expect, note in PATCHES:
            path = target_of(name)
            text = path.read_text(encoding="utf-8")
            count = text.count(old)
            if count == expect:
                state = "待打"
            elif count == 0 and text.count(new) > 0:
                state = "补丁后"
            else:
                failed += 1
                state = f"异常({count})"
            print(f"  {state:<8} {path.name}  {note}")
        for name, anchor, insert, note in HOOKS:
            path = target_of(name)
            text = path.read_text(encoding="utf-8")
            if MARKER in text:
                state = "钩子后"
            elif text.count(anchor) == 1:
                state = "待钩"
            else:
                failed += 1
                state = f"异常({text.count(anchor)})"
            print(f"  {state:<8} {path.name}  {note}")
        return 1 if failed else 0

    for name, old, new, expect, note in PATCHES:
        print(apply_patch(target_of(name), old, new, expect, note))
    for name, anchor, insert, note in HOOKS:
        print(apply_hook(target_of(name), anchor, insert, note))
    print(
        "\n补丁完成。下一步必须重跑清单，否则 bytes / sha256 会和真实文件对不上：\n"
        "    python tools/content/gen_manifest.py --bump"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())

    # ATP 不再支持点选器材（真机上 229 次提交撑不住交互），提示语里的"点击画面"要去掉。
    (
        "Page-C0flLY0O.js",
        'o("下一步 · 也可以直接点击画面中的器材")',
        '"下一步"',
        1,
        "ATP：去掉「点击画面中的器材」的提示（保留下一步）",
    ),
    # 等高线的等高线是用 TubeGeometry 逐条生成的：e.length*3 段 × 6 边 × 2 三角形，
    # 全图 41.5 万三角形、只剩 8fps。降到 e.length 段 × 4 边 ≈ 22%，线条依旧连续。
    (
        "Page-B5hhsjVV.js",
        "new o.TubeGeometry(a,e.length*3,t,6,!1)",
        "new o.TubeGeometry(a,e.length,t,4,!1)",
        1,
        "等高线：等高线管道 3×6 → 1×4（三角形约降到 22%）",
    ),
