import { api } from './client'

export interface EcosystemQuery {
  keyword: string
  industry: string
  page: number
  size: number
}

export interface EcosystemForm {
  sourceNumber: string
  libraryLevel: string
  partnerName: string
  industry: string
  scene: string
  contactName: string
  contactPhone: string
  version: number
}

export const ecosystemApi = {
  list: (params: EcosystemQuery) => api.get('/ecosystem', { params }),
  industries: () => api.get('/ecosystem/industries'),
  create: (form: EcosystemForm) => api.post('/ecosystem', form),
  update: (id: number, form: EcosystemForm) => api.put(`/ecosystem/${id}`, form),
  delete: (id: number, version: number) => api.delete(`/ecosystem/${id}`, { params: { version } }),
}
