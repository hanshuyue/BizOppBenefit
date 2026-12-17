export function industryStatusOverview(rows, industries, role) {
  const allowed = new Set((Array.isArray(industries) ? industries : []).filter(x => typeof x === 'string').map(x => x.trim()).filter(Boolean))
  const allIndustries = role === 'ADMIN' || role === 'SUPERVISOR'
  const counts = { '跟进': 0, '暂停': 0, '签约': 0, '终止': 0, '其他或未填写': 0 }
  let total = 0
  for (const row of rows || []) {
    if (!allIndustries && !allowed.has(String(row.industry || '').trim())) continue
    total++
    const status = String(row.business_status || '').trim()
    counts[Object.prototype.hasOwnProperty.call(counts, status) ? status : '其他或未填写']++
  }
  return { total, counts, industries: [...allowed], allIndustries }
}
