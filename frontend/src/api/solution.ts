import { api } from './client'

export interface SolutionReview {
  score: number
  comment: string
}

export const solutionApi = {
  list: (keyword: string) => api.get('/solutions', { params: { keyword } }),
  create: (data: FormData) => api.post('/solutions', data),
  update: (id: number, data: FormData) => api.put(`/solutions/${id}`, data),
  delete: (id: number, version: number) => api.delete(`/solutions/${id}`, { params: { version } }),
  detail: (id: number) => api.get(`/solutions/${id}`),
  file: (id: number, preview: boolean) => api.get(`/solutions/${id}/file`, { params: { preview }, responseType: 'blob' }),
  review: (id: number, review: SolutionReview) => api.post(`/solutions/${id}/reviews`, review),
}

export function solutionFileErrorMessage(status: number | undefined, preview: boolean): string {
  if (status === 404) return '方案不存在或暂无附件'
  if (preview && status === 422) return '此附件无法预览，请下载查看'
  return preview ? '预览失败，请检查网络或稍后重试' : '下载失败，请检查网络或稍后重试'
}

export const MAX_SOLUTION_FILE_SIZE = 10 * 1024 * 1024

export function solutionSaveErrorMessage(status: number | undefined): string {
  if (status === 413) return '文件超过服务器上传大小限制，请选择不超过 10MB 的文件'
  if (status === 409) return '方案编号已存在或数据已更新，请刷新后重试'
  if (status === undefined || status >= 500) return '保存结果未确认，请先查询方案后再重试'
  return '保存失败，请检查信息、权限及文件大小'
}

export function solutionActionErrorMessage(status: number | undefined, action: '删除' | '评价'): string {
  if (status === undefined || status >= 500) return `${action}结果未确认，请刷新后核对`
  if (status === 409) return action === '删除' ? '方案已更新，请刷新后重试' : '评价发生冲突，请刷新后重试'
  return `${action}失败，请检查权限或稍后重试`
}
