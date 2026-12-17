export interface Field {
  label: string
  type: 'text' | 'memo' | 'date' | 'person' | 'number' | 'radio' | 'select' | 'multi' | 'rating' | 'phone' | 'email'
  options?: string[] | null
  required: boolean
}
export interface ModuleAccess {
  scope:'none'|'own'|'all'
  submit:boolean
  editOwn:boolean
  editAll?:boolean
  exportRecords:boolean
}
export type ModulePermissions=Record<'client'|'support'|'supervisor',ModuleAccess>
export function copyPermissions(policy?:ModulePermissions|null):ModulePermissions {
  const defaults:ModuleAccess={scope:'own',submit:true,editOwn:true,exportRecords:true}
  return {client:{...policy?.client??defaults},support:{...policy?.support??defaults},supervisor:{scope:'all',submit:false,editOwn:true,editAll:true,exportRecords:true}}
}
export interface CustomModule {
  access:ModuleAccess
  permissions?:ModulePermissions|null
  id: string
  name: string
  menuGroup: string
  menuLabel: string
  fields: Field[]
  enabled: boolean
  archived: boolean
  sortOrder: number
  revision: number
  creator: string | null
  mine: boolean
  createdAt: string
  recordCount: number | null
}

export const publicGroups = ['商机管理','解决方案库','项目工具']

export interface ModuleRecord {
  id: string
  version: number
  editable: boolean
  owner: string
  time: string
  answers: { value: string, display: string }[]
}

export interface ModuleSearch {
  period?: { index:number, unit:'month'|'quarter'|'year', year:number, part:number }
  keyword: string
  filters: { index:number, text:string, lower:string, upper:string }[]
}

export const isChoice=(field:Field)=>['select','radio','multi'].includes(field.type)
export const cleanOptions=(field:Field)=>isChoice(field)
  ? (field.options??[]).map(v=>v.trim()).filter(Boolean) : []
