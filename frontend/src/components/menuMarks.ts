import {
  User, DocumentChecked, Wallet, Calendar, Van, OfficeBuilding, DataLine,
  ChatDotRound, Goods, Tickets, Grid, Flag, Location, PieChart, Bell,
  Reading, Medal, Timer, PriceTag, Compass, Monitor, Star, Stamp, Present
} from '@element-plus/icons-vue'

const categories = [
  { pattern:/客户|人员|员工|团队/, icon:User },
  { pattern:/合同|审批|签约/, icon:DocumentChecked },
  { pattern:/费用|收款|收入|财务|预算/, icon:Wallet },
  { pattern:/计划|日程|考勤/, icon:Calendar },
  { pattern:/物流|配送|车辆/, icon:Van },
  { pattern:/企业|单位|机构/, icon:OfficeBuilding },
  { pattern:/分析|统计|报表/, icon:DataLine },
  { pattern:/沟通|反馈|投诉/, icon:ChatDotRound },
  { pattern:/产品|物资|库存/, icon:Goods },
  { pattern:/工单|订单|登记/, icon:Tickets }
]
const icons = [Grid, Flag, Location, PieChart, Bell, Reading, Medal, Timer,
  PriceTag, Compass, Monitor, Star, Stamp, Present, ...categories.map(c=>c.icon)]

export function customMenuMarks(names:string[]) {
  const available = new Set(icons)
  const ordered = [...names].sort()
  const assigned = new Map<string, typeof icons[number]>()
  // Reserve matches before assigning generic icons.
  for (const name of ordered) {
    const match = categories.find(c=>c.pattern.test(name) && available.has(c.icon))
    if (match) {
      assigned.set(name,match.icon)
      available.delete(match.icon)
    }
  }
  return new Map(ordered.map((name,index) => {
    const icon = assigned.get(name) ?? available.values().next().value
    if (icon) available.delete(icon)
    return [name, { icon, badge:index+1 }]
  }))
}