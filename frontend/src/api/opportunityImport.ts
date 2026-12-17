import { api } from './client'

export interface ImportFieldSpec {
  key: string
  label: string
  stage: 'initial' | 'progress' | 'closure'
  required: boolean
  description: string
}

export interface ImportModelSummary {
  id: string
  name: string
  model: string
  configured: boolean
}

export interface ImportMetaResponse {
  model: ImportModelSummary
  allowedIndustries: string[]
  allIndustries: string[]
  districts: string[]
  categories: string[]
  purchaseMethods: string[]
  fundingSources: string[]
  businessStatuses: string[]
  progressStatuses: string[]
  closureStatuses: string[]
  supportedExtensions: string[]
  maxFileBytes: number
  fields: ImportFieldSpec[]
}

export interface SheetSummary {
  index: number
  name: string
  rowCount: number
  columnCount: number
  detectedHeaderRow: number
}

export interface TableColumnMeta {
  index: number
  header: string
  mappedField: string
  samples: string[]
}

export interface TableMeta {
  sheets: SheetSummary[]
  activeSheetIndex: number
  activeSheetName: string
  headerRow: number
  amountUnit: string
  truncated: boolean
  totalDataRows: number
  columns: TableColumnMeta[]
  headers: string[]
  rows: string[][]
  mapping: Record<string, string>
}

export interface RecognizedOpportunity {
  rowId: string
  rowIndex: number
  selected: boolean
  action: 'CREATE' | 'UPDATE_FILL' | 'UPDATE_OVERWRITE'
  targetId: number | null
  existingName: string
  industryAllowed: boolean
  missingFields: string[]
  warnings: string[]

  code: string
  name: string
  industry: string
  district: string
  groupName: string
  amount: number | null
  amountWan: number | null
  category: string
  purchaseMethod: string
  tenderDate: string
  fundingSource: string
  competitor: string
  budgetScore: string
  relationshipScore: string
  urgencyScore: string

  businessStatus: string
  progressStatus: string
  partner: string
  overview: string
  blockers: string
  genericProjectCode: string
  followUpContent: string
  nextPlan: string

  closureStatus: string
  closureDate: string
  closureSummary: string
}

export interface RecognizeResponse {
  mode: 'table' | 'document' | 'vision'
  filename: string
  aiUsed: boolean
  model: ImportModelSummary
  summary: string
  tableMeta?: TableMeta
  items: RecognizedOpportunity[]
}

export interface CommitResultItem {
  id: number
  code: string
  name: string
  industry: string
  action: 'CREATED' | 'UPDATED'
}

export interface CommitResponse {
  createdCount: number
  updatedCount: number
  items: CommitResultItem[]
}

export const MAX_IMPORT_FILE_SIZE = 10 * 1024 * 1024

export const opportunityImportApi = {
  meta: () => api.get<ImportMetaResponse>('/opportunities/import/meta'),
  recognizeFile: (formData: FormData) =>
    api.post<RecognizeResponse>('/opportunities/import/recognize-file', formData, { timeout: 150000 }),
  recognizeText: (text: string, instruction = '') =>
    api.post<RecognizeResponse>('/opportunities/import/recognize-text', { text, instruction }, { timeout: 150000 }),
  remap: (payload: {
    headers: string[]
    rows: string[][]
    mapping: Record<string, string>
    amountUnit: string
    appendUnmappedToOverview: boolean
  }) => api.post<{ items: RecognizedOpportunity[]; amountUnit: string }>('/opportunities/import/remap', payload),
  commit: (items: Record<string, unknown>[]) =>
    api.post<CommitResponse>('/opportunities/import/commit', { items }, { timeout: 60000 }),
}
