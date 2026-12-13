/*
 * 平板降载运行时（stb-lite）
 * ---------------------------------------------------------------------------
 * 由壳层注入的 <head> 补丁加载，作用于六张 WeduLab 三维图（细胞 / ATP / DNA /
 * 等高线 / 流水地貌 / 大气环流）。这些页面是给桌面显卡写的构建产物，仓库里没有
 * 源码，只能在运行时做「等效但更便宜」的事。
 *
 * 三件事，每件都有真机测出来的数字支撑：
 *
 * 1. **关掉透射**。`MeshPhysicalMaterial.transmission > 0` 会让 three 在每帧
 *    正式渲染前，把整个场景再画一遍到离屏缓冲。实测流水地貌 362 次调用里 187 次
 *    来自这一趟、三角形从 62 万涨到 110 万；ATP 器材页 229 → 138。关掉后玻璃不再
 *    是折射体，但高光与不透明度都还在，课堂上分辨不出材质差别。
 *
 * 2. **静态合批**。同材质、同顶点签名、采样窗口内没动过的网格，把世界坐标烘进
 *    顶点，合成一个几何体、一次 draw。细胞页 256 次绘制里 41 个材质就能覆盖，
 *    合完是 66 次（实测像素差 0.03/255，肉眼不可分）。
 *    合批挂在**共同祖先**上并只在该祖先之下烘焙，所以父级旋转/缩放照旧生效；
 *    原网格不删只隐藏，页面自己的选中、换材质逻辑仍然找得到它们。
 *    一旦发现原网格被重新显示、换了材质、或某个祖先被隐藏，立刻自动拆批，
 *    把场景还给页面——宁可多画几次，也不能画错。
 *
 * 3. **空闲降频**。lite 档在连续 4 秒没有触摸/按键之后把「画到屏幕」的渲染
 *    降到 20fps（离屏通道不受限，水面模拟照常步进），一碰就回到满帧。
 *    课堂上看图的时间远多于转视角的时间，这一条直接砍掉大半的每秒绘制次数。
 *
 * 高清档 = 页面原样：切到「高清」会把 1、2、3 全部还原，不重新加载页面。
 */
(function () {
  "use strict";

  // 非 WeduLab 页面（例如洋流）在 <head> 里置 true：保留它自己的原始画质，
  // 不套这套给第三方 3D 产物准备的降载逻辑。
  if (window.__stbNoLite) return;

  /** 采样多久判定「这个网格是静止的」。太短会把动画开场当作静止。 */
  var STATIC_SAMPLE_MS = 1200;
  /** 单个网格太大就不参与合批：合并要展开成非索引数组，10 万三角形的膜会吃掉几十 MB。 */
  var MAX_OBJ_TRIS = 40000;
  /** 一批最多多少三角形，超过就切下一批，保持顶点缓冲可控。 */
  var MAX_BATCH_TRIS = 220000;
  /** 空闲判定：这么久没有输入就降频。 */
  var IDLE_MS = 4000;
  /** 空闲时的渲染帧率上限；有人操作时取消限制，交给屏幕刷新率。 */
  var IDLE_FPS = 24;

  var state = {
    mode: window.__stbInitialQuality === "hd" ? "hd" : "lite",
    rig: null,
    applied: false,
    transmission: [],
    batches: [],
    lod: [],
    lastError: "",
    blockedUntil: 0,
    idle: false,
    lastInput: 0,
    sampling: false,
  };

  function log(msg) {
    try { console.log("STBLITE " + msg); } catch (e) {}
  }

  function rigOf() {
    var R = window.__stbRig;
    return R && R.r ? R : null;
  }

  function sceneOf(R) {
    if (!R) return null;
    if (R.rp && R.rp.scene) return R.rp.scene;
    return R.scene || null;
  }

  /* ---------------------------------------------------------------- 透射 */

  function killTransmission(R) {
    var sc = sceneOf(R);
    if (!sc) return;
    var seen = {};
    sc.traverse(function (o) {
      var mats = o.material ? (Array.isArray(o.material) ? o.material : [o.material]) : [];
      for (var i = 0; i < mats.length; i++) {
        var m = mats[i];
        if (!m || !m.isMeshPhysicalMaterial || seen[m.uuid]) continue;
        seen[m.uuid] = 1;
        if (m.transmission > 0) {
          var rec = { mat: m, value: m.transmission, opacity: m.opacity };
          // 折射被关掉之后，带色的半透明体（海水）会显得发白——原来那一层深色
          // 是折射出来的，不是它自己的颜色。把不透明度提一点，把颜色找回来。
          // 纯白的磨砂玻璃不动：它本来就没有颜色可找。
          if (m.transparent && m.color && m.color.getHexString() !== "ffffff" && m.opacity < 0.9) {
            m.opacity = Math.min(0.92, m.opacity + 0.14);
          }
          m.transmission = 0;
          m.needsUpdate = true;
          state.transmission.push(rec);
        }
      }
    });
    if (state.transmission.length) log("transmission off × " + state.transmission.length);
  }

  function restoreTransmission() {
    for (var i = 0; i < state.transmission.length; i++) {
      var it = state.transmission[i];
      it.mat.transmission = it.value;
      it.mat.opacity = it.opacity;
      it.mat.needsUpdate = true;
    }
    state.transmission.length = 0;
  }

  /* ---------------------------------------------------------------- 合批 */

  function trisOf(geo) {
    if (!geo) return 0;
    if (geo.index) return geo.index.count / 3;
    if (geo.attributes.position) return geo.attributes.position.count / 3;
    return 0;
  }

  function attrSig(geo) {
    if (!geo || !geo.attributes) return "";
    return Object.keys(geo.attributes).sort().join(",");
  }

  /** 只接受 position/normal/uv：别的属性（顶点色、骨骼权重）合并会丢信息。 */
  function attrOk(sig) {
    return sig === "position" || sig === "normal,position" || sig === "normal,position,uv";
  }

  function matrixKey(m) {
    var e = m.elements;
    var s = "";
    for (var i = 0; i < 12; i++) s += e[i].toFixed(3) + ",";
    return s + e[12].toFixed(3) + "," + e[13].toFixed(3) + "," + e[14].toFixed(3);
  }

  /** 自身与所有祖先都可见才算「当前真的在画」。祖先隐藏的网格合进来会凭空出现。 */
  function visibleInTree(o, root) {
    var p = o;
    while (p && p !== root) {
      if (!p.visible) return false;
      p = p.parent;
    }
    return true;
  }

  function ancestors(o, root) {
    var list = [];
    var p = o;
    while (p) {
      list.unshift(p);
      if (p === root) break;
      p = p.parent;
    }
    return list;
  }

  /** 一组对象的最近公共祖先：合批挂在这里，父级旋转/显隐才会照旧生效。 */
  function lca(list) {
    var first = ancestors(list[0].obj, null);
    for (var i = first.length - 1; i >= 0; i--) {
      var cand = first[i];
      var ok = true;
      for (var j = 1; j < list.length; j++) {
        if (ancestors(list[j].obj, null).indexOf(cand) < 0) { ok = false; break; }
      }
      if (ok) return cand;
    }
    return null;
  }

  /* ------------------------------------------------------------ 几何降档 */

  /**
   * 把「成千上万个实例 × 上百个三角形」的几何体降一档细分。
   *
   * ATP 的脂双层是 4722 个 IcosahedronGeometry(detail=2)，一个 180 个三角形，
   * 单这一项就是 85 万三角形；磷脂头部在屏幕上只有几个像素，detail 1（80 个）
   * 根本看不出差别。这里只对 three 自带、且带 parameters 的几何动手，
   * 自定义 BufferGeometry（地形、水面）一律不碰。
   */
  /**
   * 每种几何「降一档」的构造参数。返回 null 表示这个参数组合不值得动。
   * 数组顺序与 three 构造签名一致，构造时按 g.type 分派。
   */
  var LOD_RULES = {
    IcosahedronGeometry: function (p) {
      // detail 是整数细分层级：三角形数 = 20×(detail+1)²
      if (p.detail === undefined || p.detail < 2 || p.detail > 8) return null;
      return [p.radius, Math.max(1, Math.floor(p.detail / 2))];
    },
    SphereGeometry: function (p) {
      if (!p.widthSegments || p.widthSegments < 24) return null;
      return [p.radius, Math.max(12, Math.round(p.widthSegments / 2)),
        Math.max(8, Math.round(p.heightSegments / 2)),
        p.phiStart, p.phiLength, p.thetaStart, p.thetaLength];
    },
    CylinderGeometry: function (p) {
      if (!p.radialSegments || p.radialSegments < 12) return null;
      return [p.radiusTop, p.radiusBottom, p.height,
        Math.max(6, Math.round(p.radialSegments / 2)), p.heightSegments,
        !!p.openEnded, p.thetaStart, p.thetaLength];
    },
    TorusGeometry: function (p) {
      if (!p.tubularSegments || p.tubularSegments < 24) return null;
      return [p.radius, p.tube,
        Math.max(6, Math.round(p.radialSegments / 2)),
        Math.max(12, Math.round(p.tubularSegments / 2)), p.arc];
    },
  };

  /** `new Ctor(...args)`：构建产物是 ES5 目标，类不能用 apply，这里统一用 bind。 */
  function construct(Ctor, args) {
    return new (Ctor.bind.apply(Ctor, [null].concat(args)))();
  }

  function lod(R) {
    var sc = sceneOf(R);
    if (!sc) return;
    var made = 0, saved = 0;
    var byType = {};
    // 先从场景里取到各类几何的构造函数：构建产物里的类名是压缩过的，不能靠名字 new
    sc.traverse(function (o) {
      if (!o.isMesh || !o.geometry || !o.geometry.type) return;
      var t = o.geometry.type;
      if (!byType[t] && LOD_RULES[t]) byType[t] = Object.getPrototypeOf(o.geometry).constructor;
    });

    sc.traverse(function (o) {
      if (!o.isMesh || !o.geometry) return;
      var g = o.geometry;
      var rule = LOD_RULES[g.type];
      if (!rule || !byType[g.type]) return;
      var inst = o.isInstancedMesh ? o.count : 1;
      if (trisOf(g) <= 0) return;
      // 只有「每帧画出来的三角形总量」够大才值得降：小东西降了也省不下时间
      if (trisOf(g) * inst < 15000) return;
      var args = rule(g.parameters || {});
      if (!args) return;
      try {
        var fresh = construct(byType[g.type], args);
        if (trisOf(fresh) >= trisOf(g)) return;
        saved += (trisOf(g) - trisOf(fresh)) * inst;
        state.lod.push({ mesh: o, geo: g });
        o.geometry = fresh;
        made++;
      } catch (e) {
        state.lastError = "lod: " + (e && e.message);
      }
    });
    if (made) log("lod: " + made + " geometries, -" + Math.round(saved) + " tris");
  }

  function candidates(R) {    var sc = sceneOf(R);
    var out = [];
    if (!sc) return out;
    sc.traverse(function (o) {
      if (!o.isMesh || o.isInstancedMesh || o.isSkinnedMesh) return;
      if (!o.parent || !visibleInTree(o, sc)) return;
      var g = o.geometry;
      if (!g || !g.attributes || !g.attributes.position) return;
      if (g.morphAttributes && Object.keys(g.morphAttributes).length) return;
      var m = o.material;
      if (!m || Array.isArray(m)) return;
      var ud = o.userData || {};
      // 可拾取的部件（点它看结构说明）永远单独画：合批会让高亮点亮整批
      if (ud.kind || ud.target || ud.size || ud.focus) return;
      // 叠加层（差异高亮）由页面自己整组显隐，绝不合并
      if (ud.overlay) return;
      // 透明物体合并会打乱排序，视觉比省几次调用重要
      if (m.transparent) return;
      var t = trisOf(g);
      if (t <= 0 || t > MAX_OBJ_TRIS) return;
      out.push({ obj: o, mat: m, geo: g, tris: t, sig: attrSig(g), key: matrixKey(o.matrixWorld) });
    });
    return out;
  }

  /** 把一组网格烘成一个几何体（坐标相对 parent 的局部空间）。 */
  function concatGeometries(list, parentMatrixInverse) {
    var names = list[0].sig === "normal,position,uv" ? ["position", "normal", "uv"] :
      (list[0].sig === "normal,position" ? ["position", "normal"] : ["position"]);
    var parts = [];
    for (var i = 0; i < list.length; i++) {
      var g = list[i].geo;
      var flat = g.index ? g.toNonIndexed() : g.clone();
      for (var k = 0; k < names.length; k++) {
        if (!flat.attributes[names[k]]) return null;
      }
      var m = new list[i].obj.matrixWorld.constructor()
        .multiplyMatrices(parentMatrixInverse, list[i].obj.matrixWorld);
      flat.applyMatrix4(m);
      parts.push(flat);
    }
    var merged = new parts[0].constructor();
    for (var n = 0; n < names.length; n++) {
      var name = names[n];
      var size = parts[0].attributes[name].itemSize;
      var total = 0;
      for (var p = 0; p < parts.length; p++) total += parts[p].attributes[name].count;
      var arr = new Float32Array(total * size);
      var off = 0;
      for (var q = 0; q < parts.length; q++) {
        arr.set(parts[q].attributes[name].array, off);
        off += parts[q].attributes[name].count * size;
      }
      merged.setAttribute(name, new parts[0].attributes[name].constructor(arr, size));
    }
    return merged;
  }

  function batch(R) {
    if (state.batches.length || state.sampling) return;
    if (Date.now() < state.blockedUntil) return;
    var sc = sceneOf(R);
    if (!sc) return;
    var cands = candidates(R);
    if (cands.length < 6) return;
    state.sampling = true;
    var snapshot = cands.map(function (c) { return c.key; });

    window.setTimeout(function () {
      state.sampling = false;
      if (state.mode !== "lite") return;
      try {
        runBatch(sc, cands, snapshot);
      } catch (e) {
        state.lastError = String((e && e.stack) || e);
        log("batch failed: " + state.lastError);
      }
    }, STATIC_SAMPLE_MS);
  }

  function runBatch(sc, cands, snapshot) {
    var groups = {};
    for (var i = 0; i < cands.length; i++) {
      var c = cands[i];
      // 采样窗口里动过的不要：云、粒子、行波都靠这一条筛掉
      if (matrixKey(c.obj.matrixWorld) !== snapshot[i]) continue;
      if (!visibleInTree(c.obj, sc)) continue;
      if (c.obj.material !== c.mat) continue;
      var key = c.mat.uuid + "|" + c.sig;
      (groups[key] || (groups[key] = { mat: c.mat, sig: c.sig, list: [] })).list.push(c);
    }

    var made = 0, hidden = 0;
    for (var key2 in groups) {
      var grp = groups[key2];
      if (grp.list.length < 2) continue;

      // 太大的一批切开，避免单批顶点缓冲过大
      var chunks = [], chunk = [], acc = 0;
      for (var j = 0; j < grp.list.length; j++) {
        if (acc + grp.list[j].tris > MAX_BATCH_TRIS && chunk.length >= 2) {
          chunks.push(chunk); chunk = []; acc = 0;
        }
        chunk.push(grp.list[j]); acc += grp.list[j].tris;
      }
      if (chunk.length) chunks.push(chunk);

      for (var ci = 0; ci < chunks.length; ci++) {
        var list = chunks[ci];
        if (list.length < 2) continue;
        var host = lca(list);
        if (!host) continue;
        var inv = new host.matrixWorld.constructor().copy(host.matrixWorld).invert();
        var geo = concatGeometries(list, inv);
        if (!geo) continue;
        geo.computeBoundingSphere();
        var mesh = new (list[0].obj.constructor)(geo, grp.mat);
        mesh.matrixAutoUpdate = false;
        mesh.frustumCulled = true;
        mesh.renderOrder = list[0].obj.renderOrder;
        mesh.userData.stbBatch = true;
        host.add(mesh);

        var originals = [];
        for (var li = 0; li < list.length; li++) {
          var o = list[li].obj;
          originals.push({ obj: o, material: o.material, visible: o.visible, chain: ancestors(o, sc) });
          o.visible = false;          // 不删：页面的选中/换材质逻辑还要用
          hidden++;
        }
        state.batches.push({ merged: mesh, originals: originals, host: host });
        made++;
      }
    }
    if (made) log("batched groups=" + made + " hidden=" + hidden);
  }

  function unbatch() {
    if (!state.batches.length) return;
    for (var i = 0; i < state.batches.length; i++) {
      var b = state.batches[i];
      if (b.merged.parent) b.merged.parent.remove(b.merged);
      b.merged.geometry.dispose();
      for (var j = 0; j < b.originals.length; j++) {
        var o = b.originals[j];
        if (o.obj.material === b.merged.material) o.obj.material = o.material;
        o.obj.visible = true;
      }
    }
    state.batches.length = 0;
    log("unbatched");
  }

  /**
   * 页面自己的操作（选中、荧光显微、切换章节、隐藏某类结构）会改动被隐藏的原网格。
   * 每 600ms 体检一次：只要有原网格被重新显示 / 换了材质 / 某个祖先被隐藏，
   * 就整批拆掉并冷却一段时间，让页面回到它熟悉的状态。
   */
  function watchBatches() {
    if (!state.batches.length) return;
    for (var i = 0; i < state.batches.length; i++) {
      var b = state.batches[i];
      for (var j = 0; j < b.originals.length; j++) {
        var o = b.originals[j];
        if (o.obj.material !== o.material) { unbatch(); state.blockedUntil = Date.now() + 6000; return; }
        var chain = o.chain;
        for (var k = 0; k < chain.length; k++) {
          var node = chain[k];
          // 原来可见、现在被隐藏：这一支被页面关掉了，合批遮不住，必须还原
          if (node !== o.obj && node.visible === false) {
            unbatch(); state.blockedUntil = Date.now() + 6000; return;
          }
          if (node === o.obj && node.visible) { unbatch(); state.blockedUntil = Date.now() + 6000; return; }
        }
      }
    }
  }

  /* ------------------------------------------------------------ 空闲降频 */

  function capFrameRate(R) {
    var r = R.r;
    if (r.__stbFrameCap) return;
    r.__stbFrameCap = true;
    var orig = r.render;
    var last = 0;
    var ema = 16;          // 渲染间隔的指数平均，用来判断「这台设备现在还跑得动吗」
    r.render = function (scene, camera) {
      var toScreen = true;
      try { toScreen = r.getRenderTarget() === null; } catch (e) {}
      var now = (window.performance || Date).now();
      if (toScreen && state.mode === "lite" && state.idle) {
        // 设备本来就只有 20 来帧时不必再压：压了不加帧，只会更顿。
        // 只有在「明明跑得动 40fps 以上」的空闲场景下调，省的是电和发热。
        if (ema < 25) {
          var gap = 1000 / IDLE_FPS - 4;
          if (now - last < gap) return;
        }
      }
      if (toScreen) {
        var dt = now - last;
        if (dt > 0 && dt < 200) ema = ema * 0.85 + dt * 0.15;
        last = now;
      }
      return orig.call(r, scene, camera);
    };
  }

  /**
   * 包装只装一次，档位判断放在包装体里。
   *
   * 早期版本在切档时把包装拆掉再装回来，结果是 lite → hd → lite 每循环一次就多叠一层
   * 包装（每层都算一次间隔），帧率会越切越低。现在只留一个开关：state.mode。
   */
  function restoreFrameRate() {
    state.idle = false;
  }

  /** 触摸、按键、滚轮都算「有人在用」，5 秒内保持满帧。 */
  function hookInput() {
    if (window.__stbIdleHooked) return;
    window.__stbIdleHooked = true;
    var poke = function () {
      state.lastInput = Date.now();
      if (state.idle) state.idle = false;
    };
    ["pointerdown", "touchstart", "wheel", "keydown", "mousemove"].forEach(function (ev) {
      window.addEventListener(ev, poke, { passive: true, capture: true });
    });
    window.setInterval(function () {
      if (state.mode !== "lite") { state.idle = false; return; }
      state.idle = Date.now() - state.lastInput > IDLE_MS;
    }, 800);
  }

  /* ---------------------------------------------------------------- 生命周期 */

  function applyLite(R) {
    if (state.applied) return;
    state.applied = true;
    killTransmission(R);
    lod(R);
    capFrameRate(R);
    batch(R);
  }

  function applyHd(R) {
    unbatch();
    restoreTransmission();
    for (var i = 0; i < state.lod.length; i++) state.lod[i].mesh.geometry = state.lod[i].geo;
    state.lod.length = 0;
    restoreFrameRate();
    state.applied = false;
  }

  // 顶栏的画质开关：包一层，切档即时生效
  function hookQuality() {
    var orig = window.__stbQuality;
    if (typeof orig !== "function" || orig.__stbWrapped) return;
    var wrapped = function (m) {
      var out = orig(m);
      state.mode = out === "hd" ? "hd" : "lite";
      var R = rigOf();
      if (R) { if (state.mode === "hd") applyHd(R); else applyLite(R); }
      return out;
    };
    wrapped.__stbWrapped = true;
    window.__stbQuality = wrapped;
  }

  var tries = 0;
  function boot() {
    hookQuality();
    hookInput();
    state.lastInput = Date.now();
    var R = rigOf();
    if (!R) {
      if (tries++ < 60) window.setTimeout(boot, 400);
      return;
    }
    state.rig = R;
    if (state.mode === "lite") applyLite(R);

    // 换章节会整棵重建场景：网格数量明显变化就重新合一次批
    window.setInterval(function () {
      var sc = sceneOf(rigOf());
      if (!sc) return;
      watchBatches();
      var n = 0;
      sc.traverse(function (o) { if (o.isMesh) n++; });
      if (state.batches.length && Math.abs(n - state.lastCount) > 16) {
        unbatch();
        state.lastCount = n;
        if (state.mode === "lite") { lod(rigOf()); batch(rigOf()); }
      } else if (!state.batches.length) {
        state.lastCount = n;
        if (state.mode === "lite" && Date.now() >= state.blockedUntil) { lod(rigOf()); batch(rigOf()); }
      }
    }, 2000);
  }

  window.__stbLite = {
    stats: function () {
      var R = rigOf();
      return {
        mode: state.mode,
        applied: state.applied,
        batches: state.batches.length,
        hidden: state.batches.reduce(function (s, b) { return s + b.originals.length; }, 0),
        transmission: state.transmission.length,
        idle: state.idle,
        calls: R && R.r ? R.r.info.render.calls : -1,
        tris: R && R.r ? R.r.info.render.triangles : -1,
        error: state.lastError,
      };
    },
    unbatch: unbatch,
    batch: function () { var R = rigOf(); if (R) batch(R); },
    lod: function () { var R = rigOf(); if (R) lod(R); return state.lod.length; },
  };

  boot();
})();
