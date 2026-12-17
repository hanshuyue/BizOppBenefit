import { api } from './client'

export interface LoginInput {
  username: string
  password: string
}

export interface RegistrationInput {
  username: string
  displayName: string
  password: string
  industries: string[]
  role: string
}
export interface PasswordInput {
  oldPassword: string
  newPassword: string
}

export const authApi = {
  register: (registration: RegistrationInput) => api.post('/auth/register', registration),
  login: (credentials: LoginInput) => api.post('/auth/login', credentials),
  me: () => api.get('/auth/me'),
  logout: () => api.post('/auth/logout'),
  changePassword: (password: PasswordInput) => api.post('/auth/password', password),
  uploadAvatar: (data: FormData) => api.put('/auth/avatar', data),
  resetAvatar: () => api.delete('/auth/avatar'),
}
