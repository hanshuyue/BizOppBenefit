import { api } from './client'

export interface OpportunityForm {
  code: string; name: string; industry: string; district: string; groupName: string
  amount: number | null; version: number; category: string; purchaseMethod: string
  tenderDate: string | null; fundingSource: string; competitor: string
  budgetScore: string; relationshipScore: string; urgencyScore: string
}

export interface ProgressInput {
  partner: string; overview: string; blockers: string; progressStatus: string
  genericProjectCode: string; version: number
}

export interface ClosureInput {
  closureStatus: string; closureDate: string | null; closureSummary: string; version: number
}

export interface FollowUpInput { content: string; nextPlan: string }

export const opportunityApi = {
  list: () => api.get('/opportunities'),
  history: (id: number) => api.get(`/opportunities/${id}/history`),
  followUps: (id: number) => api.get(`/opportunities/${id}/follow-ups`),
  exportExcel: (id?: number) => api.get(id ? `/opportunities/${id}/export.xlsx` : '/opportunities/export.xlsx', { responseType: 'blob' }),
  exportSpecialBonds: () => api.get('/opportunities/special-bonds/export.xlsx', { responseType: 'blob' }),
  updateStatus: (id: number, status: string, version: number, progressStatus?: string) => api.put(`/opportunities/${id}/status`, { status, version, ...(progressStatus ? { progressStatus } : {}) }),
  delete: (id: number, version: number) => api.delete(`/opportunities/${id}`, { params: { version } }),
  create: (form: OpportunityForm) => api.post('/opportunities', form),
  update: (id: number, form: OpportunityForm) => api.put(`/opportunities/${id}`, form),
  updateProgress: (id: number, data: ProgressInput) => api.put(`/opportunities/${id}/progress`, data),
  updateClosure: (id: number, data: ClosureInput) => api.put(`/opportunities/${id}/closure`, data),
  addFollowUp: (id: number, data: FollowUpInput) => api.post(`/opportunities/${id}/follow-ups`, data),
  scenes: (id: number) => api.get(`/opportunities/${id}/scenes`),
  summary: (id: number) => api.post(`/opportunities/${id}/summary`),
  partners: (id: number, scene: string) => api.post(`/opportunities/${id}/partners`, { scene }),
}
