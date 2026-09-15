import { api, authStorage } from '../../api/client'
import type { AuthResponse, UserProfile } from './types'

export async function login(username: string, password: string): Promise<UserProfile> {
  const response = await api<AuthResponse>('/auth/login', {
    method: 'POST',
    skipRefresh: true,
    body: JSON.stringify({
      username,
      password,
      deviceName: navigator.userAgent.includes('Electron') ? 'Windows Desktop' : 'Web Browser',
    }),
  })
  authStorage.save(response.accessToken, response.refreshToken)
  return response.user
}

export function currentUser() {
  return api<UserProfile>('/auth/me')
}

export async function logout() {
  try {
    await api<void>('/auth/logout', { method: 'POST', skipRefresh: true })
  } finally {
    authStorage.clear()
  }
}

export { authStorage }
