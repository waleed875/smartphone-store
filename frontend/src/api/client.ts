const API_BASE = import.meta.env.VITE_API_URL ?? '/api/v1'

export class HttpError extends Error {
  constructor(
    public readonly status: number,
    public readonly code: string,
    message: string,
    public readonly fieldErrors?: Record<string, string>,
  ) {
    super(message)
  }
}

type RequestOptions = RequestInit & { skipRefresh?: boolean }

let refreshPromise: Promise<boolean> | null = null

function tokenKey(kind: 'access' | 'refresh') {
  return `smartphone-store:${kind}-token`
}

export const authStorage = {
  access: () => sessionStorage.getItem(tokenKey('access')),
  refresh: () => sessionStorage.getItem(tokenKey('refresh')),
  save(accessToken: string, refreshToken: string) {
    sessionStorage.setItem(tokenKey('access'), accessToken)
    sessionStorage.setItem(tokenKey('refresh'), refreshToken)
  },
  clear() {
    sessionStorage.removeItem(tokenKey('access'))
    sessionStorage.removeItem(tokenKey('refresh'))
  },
}

async function rotateTokens(): Promise<boolean> {
  const refreshToken = authStorage.refresh()
  if (!refreshToken) return false

  const response = await fetch(`${API_BASE}/auth/refresh`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ refreshToken }),
  })

  if (!response.ok) {
    authStorage.clear()
    return false
  }

  const body = await response.json()
  authStorage.save(body.accessToken, body.refreshToken)
  return true
}

export async function api<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const headers = new Headers(options.headers)
  const accessToken = authStorage.access()
  if (accessToken) headers.set('Authorization', `Bearer ${accessToken}`)
  if (options.body && !headers.has('Content-Type')) headers.set('Content-Type', 'application/json')

  let response = await fetch(`${API_BASE}${path}`, { ...options, headers })

  if (response.status === 401 && !options.skipRefresh && authStorage.refresh()) {
    refreshPromise ??= rotateTokens().finally(() => { refreshPromise = null })
    const refreshed = await refreshPromise
    if (refreshed) {
      const retryHeaders = new Headers(options.headers)
      const newAccessToken = authStorage.access()
      if (newAccessToken) retryHeaders.set('Authorization', `Bearer ${newAccessToken}`)
      if (options.body && !retryHeaders.has('Content-Type')) retryHeaders.set('Content-Type', 'application/json')
      response = await fetch(`${API_BASE}${path}`, { ...options, headers: retryHeaders })
    }
  }

  if (!response.ok) {
    const fallback = { code: 'HTTP_ERROR', message: 'تعذر إكمال العملية.' }
    const body = await response.json().catch(() => fallback)
    throw new HttpError(response.status, body.code ?? fallback.code, body.message ?? fallback.message, body.fieldErrors)
  }

  if (response.status === 204) return undefined as T
  return response.json() as Promise<T>
}
