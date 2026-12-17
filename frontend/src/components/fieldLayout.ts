import type { Field } from '../api/modules'
import { isChoice } from '../api/modules'

export const kinds={text:'单行文字',memo:'多行文字',number:'数字',date:'日期',person:'人员',select:'下拉选择',radio:'单选',multi:'多选',rating:'星级评分',phone:'手机号',email:'邮箱'}
export type Kind=keyof typeof kinds
export type Source={kind:Kind}|{index:number}
export const limit=30

// 插入位置是拖动前两张卡片之间的空隙，末尾的位置等于字段数。
export function place(fields:Field[],source:Source,gap:number,locked:number){
  let target=Math.max(locked,Math.min(gap,fields.length))
  if('index' in source){
    const i=source.index
    if(i<locked || i>=fields.length) return
    const [field]=fields.splice(i,1)
    if(i<target) target--
    fields.splice(target,0,field)
  }else{
    if(fields.length>=limit) return
    const type=source.kind
    let label=kinds[type], n=2
    while(fields.some(f=>f.label.trim()===label)) label=kinds[type]+n++
    const field:Field={type,label,required:false}
    if(isChoice(field)) field.options=['选项一','选项二']
    fields.splice(target,0,field)
  }
  return target
}
