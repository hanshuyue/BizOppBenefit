// 生成纯文本报告，使用测算时的快照，而非当前表单。
export function buildReport(result, metrics, constraints, annual) {
  const c=result.cfg, m=result.model
  const money=v=>Number.isFinite(v)?Number(v).toFixed(2):'—'
  const pct=v=>Number.isFinite(v)?(v*100).toFixed(2)+'%':'—'
  const weight=v=>v && v.some(x=>x>0) ? v.join('、') : '平均分配'
  const rows=['ICT 项目收益测算报告','金额单位：万元；输入为含税金额，分年明细为不含税金额。',
    '测算方向：'+(result.mode==='maxCost'?'收入反推最大支出':'支出反推最低收入'),
    '项目类型：'+(c.projectType==='advance'?'垫资':'非垫资')+'；合作方式：'+(c.mode==='invest'?'投资':'合作')+'；高价值项目：'+(c.highValue?'是':'否'),
    '协议期：'+c.years+' 年'+(c.mode==='invest'?'；折旧年限：'+c.depLife+' 年':''),
    'IT 收入：'+money(m.itRevInput)+'（税率 '+pct(m.itRevRate)+'）；CT 收入：'+money(m.ctRevInput)+'（税率 '+pct(m.ctRevRate)+'）',
    'IT 支出：'+money(m.nominalITInput)+'（税率 '+pct(m.itCostRate)+'）；CT 支出：'+money(m.ctCostInput)+'（税率 '+pct(m.ctCostRate)+'）',
    ...(c.projectType==='advance'?['IT 收入分年权重：'+weight(c.revSchedule),...(c.mode==='coop'?['IT 支出分年权重：'+weight(c.costSchedule)]:[])]:[]),
    '结论：'+(result.feasible?'满足测算条件':'未满足测算条件，以下结果为求解过程参考值，不代表可行报价。'),
    ...(result.feasible?[(result.mode==='maxCost'?'最大 IT 测算支出（含税）：'+money(result.x):'最低 IT 收入（含税）：'+money(result.itRevenue))+' 万元']:[]),
    '', '主要指标', ...metrics.map(x=>x.label+'：'+x.value), '', '管控要求检查', ...constraints.map(x=>x.name+'：'+(x.pass?'满足':'未满足')+'；当前 '+x.val+'；要求 '+x.req), '', '分年收支明细（不含税万元）']
  annual.forEach((year,index)=>{rows.push('第 '+(index+1)+' 年：'+year.map(x=>x.label+' '+money(x.value)).join('；'))})
  rows.push('','净现值按 4% 年末折现；本报告仅用于项目预评估，最终以正式评审和财务口径为准。')
  return rows.join('\n')
}

export function buildHtmlReport(result, metrics, constraints, annual) {
  const esc=value=>String(value??'').replace(/[&<>"']/g,ch=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[ch]))
  const money=value=>Number.isFinite(value)?Number(value).toFixed(2):'—'
  const pct=value=>Number.isFinite(value)?(value*100).toFixed(2)+'%':'—'
  const weight=value=>value && value.some(x=>x>0) ? value.join('、') : '平均分配'
  const c=result.cfg,m=result.model
  const input=[['测算方向',result.mode==='maxCost'?'收入反推最大支出':'支出反推最低收入'],['项目类型',c.projectType==='advance'?'垫资':'非垫资'],['合作方式',c.mode==='invest'?'投资':'合作'],['高价值项目',c.highValue?'是':'否'],['协议期',c.years+' 年'],...(c.mode==='invest'?[['折旧年限',c.depLife+' 年']]:[]),['IT 收入（含税）',money(m.itRevInput)+' 万元；税率 '+pct(m.itRevRate)],['CT 收入（含税）',money(m.ctRevInput)+' 万元；税率 '+pct(m.ctRevRate)],['IT 支出（含税）',money(m.nominalITInput)+' 万元；税率 '+pct(m.itCostRate)],['CT 支出（含税）',money(m.ctCostInput)+' 万元；税率 '+pct(m.ctCostRate)],...(c.projectType==='advance'?[['IT 收入分年权重',weight(c.revSchedule)],...(c.mode==='coop'?[['IT 支出分年权重',weight(c.costSchedule)]]:[])]:[])]
  const rows=items=>items.map(item=>'<tr><th>'+esc(item[0])+'</th><td>'+esc(item[1])+'</td></tr>').join('')
  const summary=result.feasible?(result.mode==='maxCost'?'最大 IT 测算支出（含税）：'+money(result.x):'最低 IT 收入（含税）：'+money(result.itRevenue))+' 万元':'未找到满足条件的结果。下方指标仅为求解过程参考值，不代表可行报价。'
  const checks=constraints.map(x=>'<tr><th>'+esc(x.name)+'</th><td>'+esc(x.val)+'</td><td>'+esc(x.req)+'</td><td>'+esc(x.pass?'满足':'未满足')+'</td></tr>').join('')
  const years=annual.map((year,i)=>'<section><h3>第 '+(i+1)+' 年</h3><table>'+rows(year.map(line=>[line.label,money(line.value)]))+'</table></section>').join('')
  return '<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta http-equiv="Content-Security-Policy" content="default-src \'none\'; style-src \'unsafe-inline\'"><title>ICT 项目收益测算报告</title><style>body{font-family:system-ui,"Microsoft YaHei",sans-serif;color:#17304b;max-width:960px;margin:0 auto;padding:24px;line-height:1.6}h1{font-size:26px}h2{font-size:19px;margin-top:30px}h3{font-size:15px}p{color:#5b7188}table{width:100%;border-collapse:collapse;font-size:13px;table-layout:fixed}th,td{border:1px solid #dce5ef;padding:9px;text-align:left;overflow-wrap:anywhere}th{background:#f2f6fb}.result{background:#edf5ff;border-left:4px solid #1762c8;padding:15px}.scroll{overflow:auto}@media print{body{padding:0}section{break-inside:avoid}}</style></head><body><h1>ICT 项目收益测算报告</h1><p>输入金额为含税万元；分年明细为不含税万元。</p><h2>测算输入</h2><table>'+rows(input)+'</table><h2>测算结论</h2><div class="result">'+esc(summary)+'</div><h2>主要指标</h2><table>'+rows(metrics.map(x=>[x.label,x.value]))+'</table><h2>管控要求检查</h2><div class="scroll"><table><thead><tr><th>项目</th><th>当前</th><th>要求</th><th>结果</th></tr></thead><tbody>'+checks+'</tbody></table></div><h2>分年收支明细</h2>'+years+'<p>净现值按 4% 年末折现；本报告仅用于项目预评估，最终以正式评审和财务口径为准。</p></body></html>'
}
