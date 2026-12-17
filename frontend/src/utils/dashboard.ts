export interface DashboardStageFields {
  closure_status?: unknown
  closure_date?: unknown
  closure_summary?: unknown
  partner?: unknown
  mobile_initial?: unknown
  overview?: unknown
  blockers?: unknown
  progress_status?: unknown
  generic_project_code?: unknown
  latestFollowUp?: unknown
}

export type DashboardStage = 'initial' | 'progress' | 'closure'

export function dashboardStage(row: DashboardStageFields): DashboardStage {
  if ([row.closure_status, row.closure_date, row.closure_summary].some(Boolean)) return 'closure'
  if ([row.partner, row.mobile_initial ? null : row.overview, row.blockers, row.progress_status, row.generic_project_code, row.latestFollowUp].some(Boolean)) return 'progress'
  return 'initial'
}

export type BusinessStatus = '跟进' | '暂停' | '签约' | '终止' | '未识别'

export function dashboardStatus(row: { business_status?: unknown }): BusinessStatus {
  const status = row.business_status
  return status === '跟进' || status === '暂停' || status === '签约' || status === '终止' ? status : '未识别'
}
export interface DistrictStats { name:string; total:number; initial:number; progress:number; closure:number; follow:number; paused:number; signed:number; terminated:number; amountFen:bigint; missingAmount:number }
export function districtStatistics(rows: Array<DashboardStageFields & {district?:unknown; business_status?:unknown; amount?:unknown}>): DistrictStats[] {
  const groups = new Map<string, DistrictStats>()
  for (const row of rows) {
    const name=typeof row.district==='string' && row.district.trim() ? row.district.trim() : '未填写区县'
    const group=groups.get(name) ?? {name,total:0,initial:0,progress:0,closure:0,follow:0,paused:0,signed:0,terminated:0,amountFen:0n,missingAmount:0}
    group.total++; group[dashboardStage(row)]++
    const status=dashboardStatus(row)
    if(status!=='终止'){const fen=amountInFen(row.amount);if(fen===null)group.missingAmount++;else group.amountFen+=fen}
    if(status==='跟进') group.follow++; else if(status==='暂停') group.paused++; else if(status==='签约') group.signed++; else if(status==='终止') group.terminated++
    groups.set(name,group)
  }
  return [...groups.values()].sort((a,b)=>b.total-a.total || a.name.localeCompare(b.name,'zh-CN'))
}

export function industryStatistics(rows: Array<DashboardStageFields & {industry?:unknown; business_status?:unknown; amount?:unknown}>): DistrictStats[] {
  return districtStatistics(rows.map(row => ({...row, district: typeof row.industry === 'string' && row.industry.trim() ? row.industry : '未填写行业'})))
}


function amountInFen(value:unknown): bigint | null {
  const text=typeof value==='number' && Number.isFinite(value) ? value.toFixed(2) : typeof value==='string' ? value.trim() : ''
  const match=/^(\d+)(?:\.(\d{1,2}))?$/.exec(text)
  return match ? BigInt(match[1])*100n+BigInt((match[2]||'').padEnd(2,'0')) : null
}

export interface StageAmount { stage: DashboardStage; count: number; amountFen: bigint; missing: number }
/** 每条商机按当前阶段计一次；金额在接口中为元，按分汇总；终止商机不计金额，空值单独计数。 */
export function stageAmountSummary(rows: Array<DashboardStageFields & {amount?: unknown; business_status?: unknown}>): {stages: StageAmount[]; total: {count: number; amountFen: bigint; missing: number}} {
  const stages: StageAmount[] = (['initial','progress','closure'] as const).map(stage=>({stage,count:0,amountFen:0n,missing:0}))
  const total={count:0,amountFen:0n,missing:0}
  for (const row of rows) {
    const group=stages.find(item=>item.stage===dashboardStage(row))!
    group.count++; total.count++
    if(dashboardStatus(row)==='终止')continue
    const fen=amountInFen(row.amount)
    if(fen===null){group.missing++;total.missing++;continue}
    group.amountFen+=fen;total.amountFen+=fen
  }
  return {stages,total}
}

/** 分转万元，最多显示六位小数，避免汇总时丢失分。 */
export function formatAmountWan(fen: bigint): string {
  const whole=fen/1000000n, fraction=(fen%1000000n).toString().padStart(6,'0').replace(/0+$/,'')
  return new Intl.NumberFormat('zh-CN').format(whole)+(fraction ? '.'+fraction : '')
}
