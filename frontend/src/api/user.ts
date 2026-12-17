import { api } from './client'

export interface NewUserInput {
  username: string
  displayName: string
  password: string
  role: string
  industries: string[]
}

export const userApi = {
  deletedUsers: () => api.get('/users/deleted'),
  transferOwnership: (id: number, targetUserId: number) =>
    api.post('/users/' + id + '/transfer-ownership', { targetUserId }),
  list: () => api.get('/users'),
  create: (user: NewUserInput) => api.post('/users', user),
  delete: (id: number) => api.delete("/users/" + id),
  setEnabled: (id: number, enabled: boolean) => api.put(`/users/${id}/enabled`, null, { params: { value: enabled } }),
  accountHistory: (id: number) => api.get(`/users/${id}/account-history`),
  enabledHistory: (id: number) => api.get(`/users/${id}/enabled-history`),
  industryHistory: (id: number) => api.get(`/users/${id}/industry-history`),
  roleHistory: (id: number) => api.get(`/users/${id}/role-history`),
  confirmModuleRole: (id:number,role:string) => api.put('/users/'+id+'/confirm-module-role',{role}),
  updateRole: (id: number, role: string) => api.put(`/users/${id}/role`, { role }),
  resetPassword: (id: number, newPassword: string) => api.put(`/users/${id}/password`, { newPassword }),
  industries: (id: number) => api.get(`/users/${id}/industries`),
  updateIndustries: (id: number, industries: string[]) => api.put(`/users/${id}/industries`, { industries }),
}
