export function loginErrorMessage(status?: number): string {
  if (status === 429) return '登录请求过于频繁，请稍后再试'
  if (status === 401) return '账号或密码错误，或账号尚未启用'
  return '登录失败，请检查网络或稍后重试'
}

export function registrationErrorMessage(status?: number): string {
  if (status === 429) return '注册请求过于频繁，请稍后再试'
  if (status === 409) return '账号已存在'
  return '注册失败，请检查各项信息及密码长度'
}
