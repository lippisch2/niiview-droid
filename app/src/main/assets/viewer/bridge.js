(function () {
  const canvas = document.getElementById('glCanvas');
  const niivueLib = window.niivue || window.Niivue || window;
  const Niivue = niivueLib.Niivue || niivueLib;
  const nv = new Niivue({
    backColor: [0, 0, 0, 1],
    show3Dcrosshair: true,
    isColorbar: true,
    textHeight: 0.03,
    crosshairWidth: 1,
    logging: false,
  });

  function android(method, payload) {
    try {
      if (window.AndroidHost && typeof window.AndroidHost[method] === 'function') {
        window.AndroidHost[method](payload);
      }
    } catch (e) { /* ignore */ }
  }

  let activeAxCorSag = null;
  let lastTapTime = -10000;
  let lastTapX = 0;
  let lastTapY = 0;
  let suppressDblclickUntil = 0;
  let roiMode = false;
  let roiShape = 'ellipse';
  let roiHistogram = false;
  let crosshairVisible = true;
  let savedCrosshairWidth = 1;
  let gesture = null;
  let suppressTapUntil = 0;
  let overlay = null;
  let overlayCtx = null;
  let brushPoints = null;

  function clamp(v, lo, hi) {
    return Math.max(lo, Math.min(hi, v));
  }

  function canvasPoint(clientX, clientY) {
    const rect = canvas.getBoundingClientRect();
    const sx = rect.width > 0 ? canvas.width / rect.width : 1;
    const sy = rect.height > 0 ? canvas.height / rect.height : 1;
    return [(clientX - rect.left) * sx, (clientY - rect.top) * sy];
  }

  function sliceMode(value) {
    if (value === nv.sliceTypeAxial) return 'axial';
    if (value === nv.sliceTypeCoronal) return 'coronal';
    if (value === nv.sliceTypeSagittal) return 'sagittal';
    if (value === nv.sliceTypeRender) return '3d';
    if (value === nv.sliceTypeMultiplanar) return 'mpr';
    return 'mpr';
  }

  function sliceTypeForMode(mode) {
    if (mode === 'axial') return nv.sliceTypeAxial;
    if (mode === 'coronal') return nv.sliceTypeCoronal;
    if (mode === 'sagittal') return nv.sliceTypeSagittal;
    if (mode === '3d') return nv.sliceTypeRender;
    return nv.sliceTypeMultiplanar;
  }

  function applySliceMode(mode) {
    nv.setSliceType(sliceTypeForMode(mode));
    if (mode === 'axial') activeAxCorSag = nv.sliceTypeAxial;
    else if (mode === 'coronal') activeAxCorSag = nv.sliceTypeCoronal;
    else if (mode === 'sagittal') activeAxCorSag = nv.sliceTypeSagittal;
    nv.drawScene();
    android('onSliceTypeChange', mode);
  }

  function paneModeAt(x, y) {
    if (!Array.isArray(nv.screenSlices) || nv.screenSlices.length < 1) return null;
    let tile = typeof nv.tileIndex === 'function' ? nv.tileIndex(x, y) : -1;
    if (tile < 0) {
      for (let i = 0; i < nv.screenSlices.length; i++) {
        const b = nv.screenSlices[i].leftTopWidthHeight;
        if (b && x > b[0] && y > b[1] && x < b[0] + b[2] && y < b[1] + b[3]) {
          tile = i;
          break;
        }
      }
    }
    if (tile < 0 || !nv.screenSlices[tile]) return null;
    return sliceMode(nv.screenSlices[tile].axCorSag);
  }

  function handleDoubleTap(clientX, clientY) {
    const [x, y] = canvasPoint(clientX, clientY);
    if (sliceMode(nv.opts.sliceType) === 'mpr') {
      const target = paneModeAt(x, y);
      if (target && target !== 'mpr') applySliceMode(target);
    } else {
      applySliceMode('mpr');
    }
  }

  function onTapEnd(clientX, clientY) {
    if (roiMode || performance.now() < suppressTapUntil) return;
    const now = performance.now();
    if (now - lastTapTime < 320 && Math.hypot(clientX - lastTapX, clientY - lastTapY) < 36) {
      lastTapTime = -10000;
      suppressDblclickUntil = now + 500;
      handleDoubleTap(clientX, clientY);
    } else {
      lastTapTime = now;
      lastTapX = clientX;
      lastTapY = clientY;
    }
  }

  function installDoubleTap() {
    window.addEventListener('touchend', function (ev) {
      if (ev.touches && ev.touches.length > 0) return;
      const t = ev.changedTouches && ev.changedTouches[0];
      if (t) onTapEnd(t.clientX, t.clientY);
    }, { passive: true, capture: true });

    window.addEventListener('dblclick', function (ev) {
      ev.preventDefault();
      ev.stopPropagation();
      if (performance.now() < suppressDblclickUntil) return;
      handleDoubleTap(ev.clientX, ev.clientY);
    }, true);
  }

  function screenToMM(clientX, clientY) {
    try {
      const [x, y] = canvasPoint(clientX, clientY);
      const mm = nv.screenXY2mm(x, y);
      if (!mm || !isFinite(mm[0]) || !isFinite(mm[1]) || !isFinite(mm[2])) return null;
      return [mm[0], mm[1], mm[2]];
    } catch (e) {
      return null;
    }
  }

  function ensureOverlay() {
    if (!overlay) {
      overlay = document.createElement('canvas');
      overlay.style.position = 'fixed';
      overlay.style.pointerEvents = 'none';
      overlay.style.zIndex = '10';
      document.body.appendChild(overlay);
      overlayCtx = overlay.getContext('2d');
    }
    const rect = canvas.getBoundingClientRect();
    overlay.style.left = rect.left + 'px';
    overlay.style.top = rect.top + 'px';
    overlay.style.width = rect.width + 'px';
    overlay.style.height = rect.height + 'px';
    if (overlay.width !== canvas.width) overlay.width = canvas.width;
    if (overlay.height !== canvas.height) overlay.height = canvas.height;
  }

  function clearOverlay() {
    if (overlayCtx && overlay) overlayCtx.clearRect(0, 0, overlay.width, overlay.height);
  }

  function drawOverlay(a, b) {
    if (!overlayCtx) return;
    clearOverlay();
    const ctx = overlayCtx;
    const cx = (a[0] + b[0]) * 0.5;
    const cy = (a[1] + b[1]) * 0.5;
    const rx = Math.max(1, Math.abs(b[0] - a[0]) * 0.5);
    const ry = Math.max(1, Math.abs(b[1] - a[1]) * 0.5);
    ctx.beginPath();
    ctx.ellipse(cx, cy, rx, ry, 0, 0, Math.PI * 2);
    ctx.fillStyle = 'rgba(144, 202, 249, 0.12)';
    ctx.fill();
    ctx.strokeStyle = 'rgba(144, 202, 249, 0.95)';
    ctx.lineWidth = Math.max(2, Math.round(overlay.width / 420));
    ctx.setLineDash([9, 6]);
    ctx.stroke();
    ctx.setLineDash([]);
  }

  function resetNiivueTouch() {
    if (!nv.uiData) return;
    if (nv.uiData.touchTimer) {
      clearTimeout(nv.uiData.touchTimer);
      nv.uiData.touchTimer = null;
    }
    nv.uiData.touchdown = false;
    nv.uiData.isDragging = false;
  }

  function midpoint(a, b) {
    return [(a.clientX + b.clientX) * 0.5, (a.clientY + b.clientY) * 0.5];
  }

  function touchDist(a, b) {
    return Math.max(1, Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY));
  }

  function startMulti(ev) {
    const t0 = ev.touches[0];
    const t1 = ev.touches[1];
    resetNiivueTouch();
    clearOverlay();
    if (nv.uiData) nv.uiData.multiTouchGesture = true;
    const mid = midpoint(t0, t1);
    gesture = {
      type: 'multi',
      prevDist: touchDist(t0, t1),
      prevMid: mid
    };
  }

  function updateMulti(ev) {
    if (!gesture || gesture.type !== 'multi' || ev.touches.length < 2) return;
    const t0 = ev.touches[0];
    const t1 = ev.touches[1];
    const mid = midpoint(t0, t1);
    const dist = touchDist(t0, t1);
    const g = gesture;

    const pan = nv.scene.pan2Dxyzmm;
    const z0 = (pan[3] > 0) ? pan[3] : 1;
    const ratio = dist / g.prevDist;
    const z1 = clamp(z0 * ratio, 0.05, 30);

    const m0 = screenToMM(g.prevMid[0], g.prevMid[1]);
    const m1 = screenToMM(mid[0], mid[1]);
    if (m0 && m1) {
      pan[0] += z0 * (m1[0] - m0[0]) + (z0 - z1) * m0[0];
      pan[1] += z0 * (m1[1] - m0[1]) + (z0 - z1) * m0[1];
      pan[2] += z0 * (m1[2] - m0[2]) + (z0 - z1) * m0[2];
    }
    pan[3] = z1;
    if (nv.opts.sliceType === nv.sliceTypeRender) {
      const current = nv.scene.volScaleMultiplier || 1;
      nv.scene.volScaleMultiplier = clamp(current * ratio, 0.1, 10);
    }

    g.prevDist = dist;
    g.prevMid = mid;
    nv.drawScene();
  }

  function endMulti() {
    gesture = null;
    suppressTapUntil = performance.now() + 600;
    if (nv.uiData) {
      nv.uiData.multiTouchGesture = false;
      nv.uiData.lastTwoTouchDistance = 0;
      nv.uiData.touchdown = false;
      nv.uiData.isDragging = false;
    }
  }

  function startRoi(ev) {
    const t = ev.touches[0];
    const [x, y] = canvasPoint(t.clientX, t.clientY);
    resetNiivueTouch();
    ensureOverlay();
    clearOverlay();
    brushPoints = roiShape === 'brush' ? [[x, y]] : null;
    gesture = {
      type: 'roi',
      startCanvas: [x, y],
      lastCanvas: [x, y],
      moved: false
    };
  }

  function drawBrushOverlay(points) {
    if (!overlayCtx) return;
    clearOverlay();
    const ctx = overlayCtx;
    ctx.strokeStyle = 'rgba(144, 202, 249, 0.95)';
    ctx.lineWidth = Math.max(2, Math.round(overlay.width / 420));
    ctx.lineCap = 'round';
    ctx.lineJoin = 'round';
    ctx.beginPath();
    ctx.moveTo(points[0][0], points[0][1]);
    for (let i = 1; i < points.length; i++) {
      ctx.lineTo(points[i][0], points[i][1]);
    }
    ctx.stroke();
  }

  function updateRoi(ev) {
    if (!gesture || gesture.type !== 'roi') return;
    const t = ev.touches[0];
    const [x, y] = canvasPoint(t.clientX, t.clientY);
    const s = gesture.startCanvas;
    gesture.lastCanvas = [x, y];
    if (Math.hypot(x - s[0], y - s[1]) > 6) gesture.moved = true;
    if (roiShape === 'brush') {
      brushPoints.push([x, y]);
      drawBrushOverlay(brushPoints);
    } else if (roiShape === 'rectangle') {
      drawOverlay(s, [x, y]);
    } else {
      drawOverlay(s, [x, y]);
    }
  }

  function roiFromCanvas(p0, p1, shape) {
    try {
      const t0 = nv.tileIndex(p0[0], p0[1]);
      const t1 = nv.tileIndex(p1[0], p1[1]);
      if (t0 < 0 || t0 !== t1) return null;
      const f0 = nv.canvasPos2frac(p0);
      const f1 = nv.canvasPos2frac(p1);
      if (!f0 || !(f0[0] >= 0) || !f1 || !(f1[0] >= 0)) return null;
      const v0 = nv.frac2vox(f0);
      const v1 = nv.frac2vox(f1);
      return computeRoiStats(v0, v1, shape, null);
    } catch (e) {
      return null;
    }
  }

  function endRoi(ev) {
    if (!gesture || gesture.type !== 'roi') return;
    const s = gesture.startCanvas;
    let e = gesture.lastCanvas;
    const t = ev && ev.changedTouches && ev.changedTouches[0];
    if (t) e = canvasPoint(t.clientX, t.clientY);
    const moved = gesture.moved;
    gesture = null;
    suppressTapUntil = performance.now() + 400;
    if (!moved) {
      clearOverlay();
      brushPoints = null;
      return;
    }
    drawOverlay(s, e);
    let stats = null;
    if (roiShape === 'brush' && brushPoints && brushPoints.length > 1) {
      const brushVoxels = [];
      const tile = nv.tileIndex(s[0], s[1]);
      if (tile >= 0) {
        for (let i = 0; i < brushPoints.length; i++) {
          const f = nv.canvasPos2frac(brushPoints[i]);
          if (f && f[0] >= 0) {
            const v = nv.frac2vox(f);
            brushVoxels.push(v);
          }
        }
      }
      stats = computeRoiStats(s, e, 'brush', brushVoxels);
    } else {
      stats = roiFromCanvas(s, e, roiShape);
    }
    brushPoints = null;
    if (stats) android('onRoiStats', JSON.stringify(stats));
  }

  function installTouchGestures() {
    window.addEventListener('touchstart', function (ev) {
      if (ev.touches.length >= 2) {
        ev.preventDefault();
        ev.stopPropagation();
        startMulti(ev);
      } else if (roiMode && ev.touches.length === 1) {
        ev.preventDefault();
        ev.stopPropagation();
        startRoi(ev);
      }
    }, { passive: false, capture: true });

    window.addEventListener('touchmove', function (ev) {
      if (gesture && gesture.type === 'multi') {
        ev.preventDefault();
        ev.stopPropagation();
        updateMulti(ev);
      } else if (gesture && gesture.type === 'roi') {
        ev.preventDefault();
        ev.stopPropagation();
        updateRoi(ev);
      }
    }, { passive: false, capture: true });

    window.addEventListener('touchend', function (ev) {
      if (gesture && gesture.type === 'multi') {
        ev.preventDefault();
        ev.stopPropagation();
        if (ev.touches.length < 2) endMulti();
      } else if (gesture && gesture.type === 'roi') {
        ev.preventDefault();
        ev.stopPropagation();
        if (ev.touches.length === 0) endRoi(ev);
      }
    }, { passive: false, capture: true });

    window.addEventListener('touchcancel', function (ev) {
      if (gesture && gesture.type === 'multi') {
        ev.preventDefault();
        ev.stopPropagation();
        endMulti();
      } else if (gesture && gesture.type === 'roi') {
        ev.preventDefault();
        ev.stopPropagation();
        gesture = null;
        clearOverlay();
      }
    }, { passive: false, capture: true });
  }

  function percentile(sorted, p) {
    if (sorted.length === 0) return NaN;
    const idx = (sorted.length - 1) * p;
    const lo = Math.floor(idx);
    const hi = Math.ceil(idx);
    if (lo === hi) return sorted[lo];
    return sorted[lo] * (1 - (idx - lo)) + sorted[hi] * (idx - lo);
  }

  function computeRoiStats(voxStart, voxEnd, shape, brushVoxels) {
    try {
      const vol = nv.volumes[0];
      if (!vol || !vol.img || !vol.hdr) return null;
      const hdr = vol.hdr;
      const dims = hdr.dims;
      const nx = Math.max(1, dims[1] | 0);
      const ny = Math.max(1, dims[2] | 0);
      const nz = Math.max(1, dims[3] | 0);

      let slope = Number(hdr.scl_slope);
      if (!isFinite(slope) || slope === 0) slope = 1;
      let inter = Number(hdr.scl_inter);
      if (!isFinite(inter)) inter = 0;

      const frame4D = Math.max(0, vol.frame4D | 0);
      const frameSize = nx * ny * nz;
      const frameOffset = Math.min(frame4D, Math.max(0, (dims[4] | 0) - 1)) * frameSize;

      const vals = [];

      if (shape === 'brush' && brushVoxels && brushVoxels.length > 0) {
        const seen = new Set();
        const radius = 2;
        for (let bi = 0; bi < brushVoxels.length; bi++) {
          const v = brushVoxels[bi];
          const vx = v[0] | 0;
          const vy = v[1] | 0;
          const vz = v[2] | 0;
          for (let dx = -radius; dx <= radius; dx++) {
            for (let dy = -radius; dy <= radius; dy++) {
              const nx2 = vx + dx;
              const ny2 = vy + dy;
              const nz2 = vz;
              if (nx2 < 0 || nx2 >= dims[1] || ny2 < 0 || ny2 >= dims[2]) continue;
              const key = nx2 + ',' + ny2 + ',' + nz2;
              if (seen.has(key)) continue;
              seen.add(key);
              const idx = frameOffset + nx2 + ny2 * nx + nz2 * nx * ny;
              if (idx < 0 || idx >= vol.img.length) continue;
              const value = Number(vol.img[idx]) * slope + inter;
              if (isFinite(value)) vals.push(value);
            }
          }
        }
      } else {
        let c = -1;
        let bestDiff = Infinity;
        for (let a = 0; a < 3; a++) {
          const diff = Math.abs(voxStart[a] - voxEnd[a]);
          if (diff < bestDiff) {
            bestDiff = diff;
            c = a;
          }
        }
        if (c < 0 || bestDiff > 2) return null;

        const axis0 = [0, 1, 2].filter(a => a !== c)[0];
        const axis1 = [0, 1, 2].filter(a => a !== c)[1];
        const dim = [nx, ny, nz];
        let lo0 = Math.max(0, Math.min(voxStart[axis0], voxEnd[axis0]));
        let hi0 = Math.min(dim[axis0] - 1, Math.max(voxStart[axis0], voxEnd[axis0]));
        let lo1 = Math.max(0, Math.min(voxStart[axis1], voxEnd[axis1]));
        let hi1 = Math.min(dim[axis1] - 1, Math.max(voxStart[axis1], voxEnd[axis1]));
        if (hi0 < lo0 || hi1 < lo1) return null;

        const slice = clamp(Math.round((voxStart[c] + voxEnd[c]) * 0.5), 0, dim[c] - 1);
        const cx = (lo0 + hi0) * 0.5;
        const cy = (lo1 + hi1) * 0.5;
        const rx = (hi0 - lo0) * 0.5;
        const ry = (hi1 - lo1) * 0.5;

        const area = (hi0 - lo0 + 1) * (hi1 - lo1 + 1);
        const maxSamples = 400000;
        const stride = Math.max(1, Math.ceil(Math.sqrt(area / maxSamples)));

        const pos = [0, 0, 0];
        pos[c] = slice;
        for (let i0 = lo0; i0 <= hi0; i0 += stride) {
          const dx = rx > 0 ? (i0 - cx) / rx : 0;
          for (let i1 = lo1; i1 <= hi1; i1 += stride) {
            const dy = ry > 0 ? (i1 - cy) / ry : 0;
            if (shape === 'ellipse' && dx * dx + dy * dy > 1.0001) continue;
            pos[axis0] = i0;
            pos[axis1] = i1;
            const idx = frameOffset + pos[0] + pos[1] * nx + pos[2] * nx * ny;
            if (idx < 0 || idx >= vol.img.length) continue;
            const value = Number(vol.img[idx]) * slope + inter;
            if (isFinite(value)) vals.push(value);
          }
        }
      }

      if (vals.length === 0) return null;

      let sum = 0;
      let min = Infinity;
      let max = -Infinity;
      for (let i = 0; i < vals.length; i++) {
        const x = vals[i];
        sum += x;
        if (x < min) min = x;
        if (x > max) max = x;
      }
      const n = vals.length;
      const mean = sum / n;
      let m2 = 0, m3 = 0, m4 = 0;
      for (let i = 0; i < n; i++) {
        const d = vals[i] - mean;
        const d2 = d * d;
        m2 += d2;
        m3 += d2 * d;
        m4 += d2 * d2;
      }
      m2 /= n; m3 /= n; m4 /= n;
      const stdev = n > 1 ? Math.sqrt(m2 * n / (n - 1)) : 0;
      const skew = m2 > 0 ? m3 / Math.pow(m2, 1.5) : 0;
      const kurt = m2 > 0 ? (m4 / (m2 * m2)) - 3 : 0;

      const sorted = Float64Array.from(vals);
      sorted.sort();

      const result = {
        n: n,
        mean: mean,
        min: min,
        max: max,
        stdev: stdev,
        skew: skew,
        kurt: kurt,
        p10: percentile(sorted, 0.10),
        p75: percentile(sorted, 0.75),
        p90: percentile(sorted, 0.90)
      };

      if (roiHistogram && n > 0) {
        const binCount = 25;
        const binWidth = (max - min) / binCount;
        const bins = new Int32Array(binCount);
        for (let i = 0; i < vals.length; i++) {
          let binIdx = Math.floor((vals[i] - min) / binWidth);
          if (binIdx >= binCount) binIdx = binCount - 1;
          if (binIdx < 0) binIdx = 0;
          bins[binIdx]++;
        }
        result.histogramBins = Array.from(bins);
        result.histogramBinMin = min;
        result.histogramBinMax = max;
      }

      return result;
    } catch (e) {
      return null;
    }
  }

  function crosshairAxis(axCorSag) {
    if (axCorSag === nv.sliceTypeAxial) return 2;
    if (axCorSag === nv.sliceTypeCoronal) return 1;
    if (axCorSag === nv.sliceTypeSagittal) return 0;
    return -1;
  }

  function reportVolumeInfo() {
    try {
      if (nv.volumes.length < 1) { android('onVolumeInfo', '{}'); return; }
      const v = nv.volumes[0];
      android('onVolumeInfo', JSON.stringify({
        nFrame4D: v.nFrame4D || 1,
        frame4D: v.frame4D || 0
      }));
    } catch (e) { /* ignore */ }
  }

  nv.onLocationChange = function (data) {
    try {
      const mm = data && data.mm ? Array.from(data.mm) : null;
      const vox = data && data.vox ? Array.from(data.vox) : null;
      let val = null;
      if (data && Array.isArray(data.values) && data.values.length > 0) {
        const v0 = data.values[0];
        val = (v0 && typeof v0.value === 'number') ? v0.value : null;
      }
      const ax = data && typeof data.axCorSag === 'number' ? data.axCorSag : null;
      if (ax !== null) activeAxCorSag = ax;
      const frac = data && data.frac ? Array.from(data.frac) : null;
      android('onVoxelInfo', JSON.stringify({ mm, vox, val }));
      android('onCrosshair', JSON.stringify({
        frac: frac,
        axis: ax === null ? -1 : crosshairAxis(ax)
      }));
    } catch (e) { /* ignore */ }
  };

  nv.onFrameChange = function (vol, frame4D) {
    try {
      android('onFrameChange', JSON.stringify({ frame4D: frame4D, nFrame4D: vol ? (vol.nFrame4D || 1) : 1 }));
    } catch (e) { /* ignore */ }
  };

  async function init() {
    try {
      await nv.attachToCanvas(canvas);
      if (typeof nv.drawCrossLines === 'function') {
        const originalDrawCrossLines = nv.drawCrossLines;
        nv.drawCrossLines = function () {
          if (!crosshairVisible) return;
          return originalDrawCrossLines.apply(this, arguments);
        };
      }
      nv.setSliceType(nv.sliceTypeMultiplanar);
      nv.opts.multiplanarForceRender = true;
      nv.setClipPlane([0.0, 180, 40]);
      nv.drawScene();
      installDoubleTap();
      installTouchGestures();
      window.MRIcroGLBridge = {
        loadVolume: async function (url, colormap) {
          try {
            await nv.loadVolumes([{ url: url, colormap: colormap || 'gray' }]);
            nv.setSliceType(nv.sliceTypeMultiplanar);
            nv.drawScene();
            clearOverlay();
            reportVolumeInfo();
          } catch (e) {
            android('onLoadError', String(e && e.message ? e.message : e));
          }
        },
        setFrame4D: function (frame) {
          if (nv.volumes.length < 1) return;
          const v = nv.volumes[0];
          const max = Math.max(0, (v.nFrame4D || 1) - 1);
          const f = Math.max(0, Math.min(max, Math.round(Number(frame))));
          nv.setFrame4D(v.id, f);
        },
        loadOverlay: async function (url, colormap, opacity) {
          try {
            await nv.addVolumeFromUrl({ url: url, colormap: colormap || 'hot', opacity: opacity == null ? 0.5 : opacity });
            nv.drawScene();
          } catch (e) { android('onLoadError', String(e)); }
        },
        setSliceType: function (mode) {
          const m = String(mode || '').toLowerCase();
          if (typeof nv.setSliceMM === 'function') nv.setSliceMM(m === 'native' || m === 'acq' || m === 'acquisition');
          if (m === 'axial') nv.setSliceType(nv.sliceTypeAxial);
          else if (m === 'coronal') nv.setSliceType(nv.sliceTypeCoronal);
          else if (m === 'sagittal') nv.setSliceType(nv.sliceTypeSagittal);
          else if (m === 'mpr') nv.setSliceType(nv.sliceTypeMultiplanar);
          else if (m === 'native' || m === 'acq' || m === 'acquisition') {
            nv.setSliceType(nv.sliceTypeMultiplanar);
            const vol = nv.volumes[0];
            if (vol && vol.permRAS && nv.volumes.length > 0) {
              const p = vol.permRAS;
              let axis = 2; // default axial
              for (let i = 0; i < 3; i++) {
                if (Math.abs(p[i]) === 3) { axis = i; break; }
              }
              if (axis === 0) { nv.setSliceType(nv.sliceTypeSagittal); activeAxCorSag = nv.sliceTypeSagittal; }
              else if (axis === 1) { nv.setSliceType(nv.sliceTypeCoronal); activeAxCorSag = nv.sliceTypeCoronal; }
              else { nv.setSliceType(nv.sliceTypeAxial); activeAxCorSag = nv.sliceTypeAxial; }
            }
          }
          else if (m === '3d') { nv.opts.multiplanarForceRender = false; nv.setSliceType(nv.sliceTypeRender); }
          else if (m === 'mosaic') nv.setSliceType(nv.sliceTypeMultiplanar);
          nv.drawScene();
        },

        setColormap: function (name) {
          if (nv.volumes.length < 1) return;
          nv.volumes[0].colormap = name;
          nv.updateGLVolume();
        },
        setWindowLevel: function (min, max) {
          if (nv.volumes.length < 1) return;
          nv.volumes[0].cal_min = Number(min);
          nv.volumes[0].cal_max = Number(max);
          nv.updateGLVolume();
        },
        setClipPlane: function (azimuth, elevation, depth) {
          nv.setClipPlane([Number(depth), Number(azimuth), Number(elevation)]);
          nv.drawScene();
        },
        setSliceFraction: function (frac) {
          if (nv.volumes.length < 1) return;
          const f = Math.max(0, Math.min(1, Number(frac)));
          let ax = 2; // axial by default
          const st = nv.opts.sliceType;
          if (st === nv.sliceTypeCoronal) ax = 1;
          else if (st === nv.sliceTypeSagittal) ax = 0;
          else if (st === nv.sliceTypeAxial) ax = 2;
          else if (st === nv.sliceTypeRender) return;
          else if (st === nv.sliceTypeMultiplanar) {
            if (activeAxCorSag === nv.sliceTypeCoronal) ax = 1;
            else if (activeAxCorSag === nv.sliceTypeSagittal) ax = 0;
            else ax = 2;
          }
          nv.scene.crosshairPos[ax] = f;
          nv.drawScene();
        },
        resetView: function () {
          if (nv.volumes.length > 0) {
            nv.volumes[0].cal_min = nv.volumes[0].global_min;
            nv.volumes[0].cal_max = nv.volumes[0].global_max;
          }
          nv.setClipPlane([0.0, 180, 40]);
          nv.opts.isAdditiveBlend = false;
          nv.opts.isAlphaClipDark = false;
          nv.setSliceType(nv.sliceTypeMultiplanar);
          nv.scene.pan2Dxyzmm[0] = 0;
          nv.scene.pan2Dxyzmm[1] = 0;
          nv.scene.pan2Dxyzmm[2] = 0;
          nv.scene.pan2Dxyzmm[3] = 1;
          nv.drawScene();
        },
        setCrosshairVisible: function (visible) {
          crosshairVisible = !!visible;
          if (crosshairVisible) {
            if (!(savedCrosshairWidth > 0)) savedCrosshairWidth = 1;
            nv.opts.crosshairWidth = savedCrosshairWidth;
            nv.opts.show3Dcrosshair = true;
          } else {
            if (nv.opts.crosshairWidth > 0) savedCrosshairWidth = nv.opts.crosshairWidth;
            nv.opts.crosshairWidth = 0;
            nv.opts.show3Dcrosshair = false;
          }
          nv.drawScene();
        },
        setRoiMode: function (enabled) {
          roiMode = !!enabled;
          gesture = null;
          clearOverlay();
          suppressTapUntil = performance.now() + 250;
        },
        clearRoiStats: function () {
          android('onRoiStats', '');
        },
        setRoiShape: function (shape) {
          const allowed = ['ellipse', 'rectangle', 'brush'];
          roiShape = allowed.indexOf(String(shape)) >= 0 ? String(shape) : 'ellipse';
          gesture = null;
          clearOverlay();
        },
        setRoiHistogram: function (enabled) {
          roiHistogram = !!enabled;
        },
      };
      if (nv.volumes.length < 1) {
        try {
          console.error('loading sample.nii...');
          await nv.loadVolumes([{ url: 'sample.nii', colormap: 'gray' }]);
          console.error('sample loaded, volumes=' + nv.volumes.length);
          nv.setSliceType(nv.sliceTypeMultiplanar);
          nv.drawScene();
          reportVolumeInfo();
          android('onSampleVolume');
        } catch (e) {
          console.error('sample load failed:', e);
          android('onLoadError', 'sample load failed: ' + String(e && e.message ? e.message : e));
        }
      }
      android('onViewerReady', 'ok');
    } catch (e) {
      console.error('init failed:', e);
      android('onLoadError', String(e && e.message ? e.message : e));
    }
  }

  init();
})();
