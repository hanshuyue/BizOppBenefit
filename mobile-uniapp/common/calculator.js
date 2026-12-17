// 与电脑端 ict-benefit-calculator.html 的计算核心保持一致。
function buildModel(cfg) {
  const years = cfg.years;
  const factor = cfg.highValue ? getLimits(cfg).factor : 1;

  // 含税 → 不含税：反推净额，内部计算全程用不含税
  const itRevInput = Math.max(0, cfg.itRevenue || 0);      // 含税 IT收入
  const ctRevInput = Math.max(0, cfg.ctRevenue || 0);      // 含税 CT收入
  const nominalITInput = Math.max(0, cfg.nominalIT || 0);  // 含税 IT测算支出（求解变量）
  const ctCostInput = Math.max(0, cfg.ctCost || 0);        // 含税 CT支出

  const itRevRate = cfg.itRevRate || 0;     // 6% / 9%
  const ctRevRate = cfg.ctRevRate || 0;     // 6% / 9%
  const itCostRate = cfg.itCostRate || 0;   // 1% / 3% / 6% / 9% / 13%
  const ctCostRate = cfg.ctCostRate || 0;   // 6% / 9%

  const itRev = itRevInput / (1 + itRevRate);      // 不含税
  const ctRev = ctRevInput / (1 + ctRevRate);      // 不含税
  const nominalIT = nominalITInput / (1 + itCostRate);  // 不含税测算支出
  const ctCost = ctCostInput / (1 + ctCostRate);  // 不含税 CT支出
  const actualIT = nominalIT * factor;

  const totalRev = itRev + ctRev;        // 不含税收入合计
  const totalCost = nominalIT + ctCost;  // 不含税支出合计

  // 含税/不含税/税金 分解（展示用）
  const inputTotalRev = itRevInput + ctRevInput;
  const inputTotalCost = nominalITInput + ctCostInput;
  const taxITRev = itRevInput - itRev;
  const taxCTRev = ctRevInput - ctRev;
  const taxITCost = nominalITInput - nominalIT;
  const taxCTCost = ctCostInput - ctCost;
  const totalTaxOut = taxITRev + taxCTRev;
  const totalTaxIn = taxITCost + taxCTCost;

  // 先按均匀初始化，后面垫资模式会覆盖
  const revIT = new Array(years).fill(itRev / years);
  const revCT = new Array(years).fill(ctRev / years);
  const costITNominal = new Array(years).fill(0);
  const costITActual = new Array(years).fill(0);
  const costCT = new Array(years).fill(0);

  // 垫资模式：IT收入按 revSchedule 分年权重分配
  if (cfg.projectType === 'advance') {
    const raw = cfg.revSchedule && cfg.revSchedule.length === years ? cfg.revSchedule : null;
    if (raw) {
      const weights = raw.map(v => Math.max(0, Number(v) || 0));
      const sumW = weights.reduce((a, b) => a + b, 0);
      if (sumW > 0) {
        for (let t = 0; t < years; t++) revIT[t] = itRev * weights[t] / sumW;
      }
    }
  }

  if (cfg.mode === 'invest') {
    // 投资模式：IT/CT支出全部第一年
    costITNominal[0] = nominalIT;
    costITActual[0] = actualIT;
    costCT[0] = ctCost;
  } else if (cfg.projectType === 'nonAdvance') {
    // 非垫资合作：支出均匀
    for (let t = 0; t < years; t++) {
      costITNominal[t] = nominalIT / years;
      costITActual[t] = actualIT / years;
      costCT[t] = ctCost / years;
    }
  } else {
    // 垫资合作：IT支出按 costSchedule 分年权重分配
    const raw = cfg.costSchedule && cfg.costSchedule.length === years ? cfg.costSchedule : new Array(years).fill(1);
    const weights = raw.map(v => Math.max(0, Number(v) || 0));
    const sumW = weights.reduce((a, b) => a + b, 0);
    for (let t = 0; t < years; t++) {
      const w = sumW > 0 ? weights[t] / sumW : 1 / years;
      costITNominal[t] = nominalIT * w;
      costITActual[t] = actualIT * w;
      costCT[t] = ctCost / years;
    }
  }

  const dep = new Array(years).fill(0);
  if (cfg.mode === 'invest') {
    const annual = nominalIT / cfg.depLife;
    for (let t = 0; t < years; t++) {
      if (t < cfg.depLife) dep[t] = annual;
    }
  }

  const rev = revIT.map((v, t) => v + revCT[t]);
  const cost = costITNominal.map((v, t) => v + costCT[t]);
  const profit = rev.map((v, t) => cfg.mode === 'invest' ? v - dep[t] - costCT[t] : v - cost[t]);
  const cf = rev.map((v, t) => v - cost[t]);
  const discount = cfg.discount || 0.04;
  const pvCF = cf.map((v, t) => v / Math.pow(1 + discount, t + 1));
  const cum = [];
  const cumD = [];
  let c = 0, cd = 0;
  for (let t = 0; t < years; t++) {
    c += cf[t]; cd += pvCF[t];
    cum.push(c); cumD.push(cd);
  }

  return {
    years, revIT, revCT, rev, costITNominal, costITActual, costCT, cost, dep, profit, cf, pvCF, cum, cumD,
    totalRev, totalCost, actualIT, nominalIT, factor,
    // 含税 / 不含税 / 税金分解（展示用）
    itRev, ctRev, ctCost,  // 不含税基础金额
    inputTotalRev, inputTotalCost,
    itRevInput, ctRevInput, nominalITInput, ctCostInput,
    taxITRev, taxCTRev, taxITCost, taxCTCost,
    totalTaxOut, totalTaxIn,
    itRevRate, ctRevRate, itCostRate, ctCostRate
  };
}

function getLimits(cfg) {
  const l = cfg.limits || {};
  return {itMargin:l.itMargin ?? 0.03, overallMargin:l.overallMargin ?? 0.08,
    npvr:l.npvr ?? 0, highNpvr:l.highNpvr ?? 0.12, irr:l.irr ?? 0.04,
    ctShare:l.ctShare ?? 0.10, payback:l.payback ?? cfg.years, factor:l.factor ?? 0.94};
}
function computePayback(flows, costs, revenues) {
  let cum = 0, started = false;
  for (let t = 0; t < flows.length; t++) {
    const cost = costs[t], revenue = revenues[t];
    if (!started && cost === 0 && revenue === 0) continue;
    const first = !started;
    started = true;
    const prev = cum;
    cum += flows[t];
    if (cum >= -1e-9) {
      if (first) {
        if (revenue > 0) return t + Math.max(0, cost / revenue);
        return cost > 0 ? Infinity : t;
      }
      const denom = flows[t];
      if (denom > 0) return t + (-prev) / denom;
      return t;
    }
  }
  return started ? Infinity : 0;
}

function computeIRR(cf) {
  const hasNeg = cf.some(v => v < 0);
  const hasPos = cf.some(v => v > 0);
  if (!hasNeg && hasPos) return Infinity;
  if (!hasPos) return -Infinity;
  const npvAt = (r) => cf.reduce((s, v, i) => s + v / Math.pow(1 + r, i + 1), 0);
  let lo = -0.9999, hi = 10;
  let flo = npvAt(lo), fhi = npvAt(hi);
  if (fhi > 0) return Infinity;
  if (flo * fhi > 0) {
    let prevR = lo, prevV = flo;
    for (let r = -0.99; r <= 10.0001; r += 0.01) {
      const v = npvAt(r);
      if (prevV * v <= 0) { lo = prevR; hi = r; flo = prevV; fhi = v; break; }
      prevR = r; prevV = v;
    }
    if (flo * fhi > 0) return NaN;
  }
  for (let i = 0; i < 200; i++) {
    const mid = (lo + hi) / 2;
    const fm = npvAt(mid);
    if (Math.abs(fm) < 1e-8) return mid;
    if (flo * fm <= 0) { hi = mid; fhi = fm; } else { lo = mid; flo = fm; }
  }
  return (lo + hi) / 2;
}

function computeMetrics(model, cfg) {
  const discount = cfg.discount || 0.04;
  const npv = model.pvCF.reduce((a, b) => a + b, 0);
  const pvCost = model.cost.reduce((s, v, t) => s + v / Math.pow(1 + discount, t + 1), 0);
  const npvr = pvCost > 0 ? npv / pvCost : (npv > 0 ? Infinity : 0);
  // 毛利率、占比 全部用不含税口径
  const itMargin = model.itRev > 0
    ? (model.itRev - model.nominalIT) / model.itRev
    : (model.nominalIT === 0 ? 1 : -Infinity);
  const overallMargin = model.totalRev > 0 ? (model.totalRev - model.totalCost) / model.totalRev : 0;
  const ctShare = model.totalRev > 0 ? model.ctRev / model.totalRev : 0;
  const staticPayback = computePayback(model.cf, model.cost, model.rev);
  const dynamicPayback = computePayback(
    model.pvCF,
    model.cost.map((v, t) => v / Math.pow(1 + discount, t + 1)),
    model.rev.map((v, t) => v / Math.pow(1 + discount, t + 1))
  );
  const irr = cfg.mode === 'invest' ? computeIRR(model.cf) : NaN;
  return {
    npv, pvCost, npvr, itMargin, overallMargin, ctShare,
    staticPayback, dynamicPayback, irr,
    totalRev: model.totalRev, totalCost: model.totalCost, actualIT: model.actualIT
  };
}

function checkFinancial(m, cfg) {
  const tol = 1e-7;
  const l = getLimits(cfg);
  if (!(m.itMargin >= l.itMargin - tol)) return false;
  const npvThreshold = cfg.highValue ? l.highNpvr : l.npvr;
  if (!(m.npvr > npvThreshold)) return false;
  if (cfg.mode === 'coop') {
    if (!(m.overallMargin >= l.overallMargin - tol)) return false;
    if (!(m.staticPayback < l.payback - tol)) return false;
  } else {
    if (!(m.irr === Infinity || (Number.isFinite(m.irr) && m.irr >= l.irr - tol))) return false;
    if (!(m.dynamicPayback < l.payback - tol)) return false;
  }
  return true;
}

function evalModel(cfg) {
  const model = buildModel(cfg);
  return { model, metrics: computeMetrics(model, cfg) };
}

function solveMaxCost(cfg) {
  const factor = cfg.highValue ? getLimits(cfg).factor : 1;
  // IT毛利 3% 约束下的最大含税IT支出（绝对上界）
  // 不含税：nominalIT <= 0.97 * itRev
  // 含税：x / (1+itCostRate) <= 0.97 * cfg.itRevenue / (1+itRevRate)
  const itRevRate = cfg.itRevRate || 0;
  const itCostRate = cfg.itCostRate || 0;
  const maxByMargin = cfg.itRevenue > 0
    ? (1 - getLimits(cfg).itMargin) * cfg.itRevenue * (1 + itCostRate) / (1 + itRevRate)
    : 0;
  const hi = Math.max(0, maxByMargin);
  const at = (x) => {
    const c = { ...cfg, nominalIT: x };
    const { model, metrics } = evalModel(c);
    return { x, model, metrics, cfg: c };
  };
  const ctOk = (m) => !cfg.highValue || m.ctShare > getLimits(cfg).ctShare;
  const feasible = (x) => checkFinancial(at(x).metrics, cfg);

  if (!feasible(0)) {
    return { ...at(0), feasible: false, mode: 'maxCost', reason: 'financial' };
  }
  let lo = 0, h = hi;
  for (let i = 0; i < 80; i++) {
    const mid = (lo + h) / 2;
    if (feasible(mid)) lo = mid; else h = mid;
  }
  const best = at(lo);
  const ok = ctOk(best.metrics);
  return { ...best, feasible: ok, mode: 'maxCost', reason: ok ? null : 'ct' };
}

function solveMinRevenue(cfg) {
  const at = (itRev) => {
    const c = { ...cfg, itRevenue: itRev };
    const { model, metrics } = evalModel(c);
    return { itRevenue: itRev, model, metrics, cfg: c };
  };
  const financialFeasible = (itRev) => checkFinancial(at(itRev).metrics, cfg);
  let hi = Math.max(1, (cfg.nominalIT + cfg.ctCost) * 20 + 1);
  let iter = 0;
  while (!financialFeasible(hi) && hi < 1e12 && iter < 80) {
    hi *= 2; iter++;
  }
  if (!financialFeasible(hi)) {
    return { ...at(hi), feasible: false, mode: 'minRevenue', reason: 'financial' };
  }
  let lo = 0;
  for (let i = 0; i < 80; i++) {
    const mid = (lo + hi) / 2;
    if (financialFeasible(mid)) hi = mid; else lo = mid;
  }
  const best = at(hi);
  const ctOk = !cfg.highValue || best.metrics.ctShare > getLimits(cfg).ctShare;
  return { ...best, feasible: ctOk, mode: 'minRevenue', reason: ctOk ? null : 'ct' };
}




const fmtMoney = (v, digits = 2) => {
  if (v === Infinity) return '∞';
  if (v === -Infinity) return '-∞';
  if (!Number.isFinite(v)) return '—';
  return v.toLocaleString('zh-CN', { minimumFractionDigits: digits, maximumFractionDigits: digits });
};
const fmtPct = (v) => {
  if (v === Infinity) return '∞';
  if (v === -Infinity) return '-∞';
  if (!Number.isFinite(v)) return '—';
  return (v * 100).toFixed(2) + '%';
};
const fmtYears = (v) => {
  if (v === Infinity) return '∞';
  if (!Number.isFinite(v)) return '—';
  const t = Math.floor(v * 100) / 100;
  return t.toFixed(2) + ' 年';
};

function fmtStrictPct(value, threshold) {
  const shown = fmtPct(value);
  return Number.isFinite(value) && value > threshold && shown === fmtPct(threshold)
    ? shown + '（高于门槛，四舍五入）' : shown;
}

function buildConstraintItems(m, cfg, nominal, actualIT) {
  const tol = 1e-7;
  const items = [];
  const l = getLimits(cfg);
  items.push({
    name: 'IT部分毛利率', req: `≥ ${fmtPct(l.itMargin)}`, val: fmtPct(m.itMargin),
    pass: Number.isFinite(m.itMargin) && m.itMargin >= l.itMargin - tol
  });
  if (cfg.mode === 'coop') {
    items.push({
      name: '整体毛利率', req: `≥ ${fmtPct(l.overallMargin)}`, val: fmtPct(m.overallMargin),
      pass: m.overallMargin >= l.overallMargin - tol
    });
    items.push({
      name: '净现值率', req: `> ${fmtPct(cfg.highValue ? l.highNpvr : l.npvr)}`, val: fmtStrictPct(m.npvr, cfg.highValue ? l.highNpvr : l.npvr),
      pass: m.npvr > (cfg.highValue ? l.highNpvr : l.npvr)
    });
    items.push({
      name: '静态回收期', req: `< ${l.payback} 年`, val: fmtYears(m.staticPayback),
      pass: m.staticPayback < l.payback - tol
    });
  } else {
    items.push({
      name: '内部收益率 IRR', req: `≥ ${fmtPct(l.irr)}`, val: fmtPct(m.irr),
      pass: m.irr === Infinity || (Number.isFinite(m.irr) && m.irr >= l.irr - tol)
    });
    items.push({
      name: '净现值率', req: `> ${fmtPct(cfg.highValue ? l.highNpvr : l.npvr)}`, val: fmtStrictPct(m.npvr, cfg.highValue ? l.highNpvr : l.npvr),
      pass: m.npvr > (cfg.highValue ? l.highNpvr : l.npvr)
    });
    items.push({
      name: '动态回收期', req: `< ${l.payback} 年`, val: fmtYears(m.dynamicPayback),
      pass: m.dynamicPayback < l.payback - tol
    });
  }
  if (cfg.highValue) {
    items.push({
      name: 'CT收入占比', req: `> ${fmtPct(l.ctShare)}`, val: fmtStrictPct(m.ctShare, l.ctShare),
      pass: m.ctShare > l.ctShare
    });
    items.push({
      name: '实际支出折算', req: `实际 = ${l.factor} × 测算`,
      val: `${fmtMoney(actualIT)} = ${l.factor} × ${fmtMoney(nominal)}`, pass: true
    });
  }
  return items;
}

export { buildModel, getLimits, computeMetrics, checkFinancial, evalModel, solveMaxCost, solveMinRevenue, buildConstraintItems };
