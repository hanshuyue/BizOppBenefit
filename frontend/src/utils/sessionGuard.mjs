export function isCurrentSessionUnauthorized(status, url, requestAuthorization, currentToken) {
  return status === 401 && !url?.includes('/auth/login') && !!currentToken && requestAuthorization === `Bearer ${currentToken}`
}
