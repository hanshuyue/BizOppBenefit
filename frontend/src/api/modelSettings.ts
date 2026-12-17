import { api } from './client'

export interface ModelProfile {
  id: string
  name: string
  baseUrl: string
  model: string
  apiKey?: string
  hasKey?: boolean
}

export interface ModelCatalog {
  activeModelId: string
  models: ModelProfile[]
}

export interface ModelTestResponse {
  reply: string
  latencyMs?: number
  model?: string
}

export const modelSettingsApi = {
  get: () => api.get<ModelCatalog>('/model-settings'),
  update: (settings: ModelCatalog) => api.put('/model-settings', settings),
  test: (prompt: string, target?: Pick<ModelProfile, 'id' | 'baseUrl' | 'model' | 'apiKey'>) =>
    api.post<ModelTestResponse>(
      '/model-settings/test',
      target
        ? { prompt, id: target.id, baseUrl: target.baseUrl, model: target.model, apiKey: target.apiKey || '' }
        : { prompt },
      { timeout: 60000 }
    ),
  available: (profile: ModelProfile) =>
    api.post<{ models: string[] }>(
      '/model-settings/available-models',
      { id: profile.id, baseUrl: profile.baseUrl, apiKey: profile.apiKey || '' },
      { timeout: 35000 }
    ),
}
