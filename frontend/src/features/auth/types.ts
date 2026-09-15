export type UserProfile = {
  id: string
  username: string
  displayName: string
  roles?: string[]
  permissions?: string[]
  authorities?: string[]
}

export type AuthResponse = {
  accessToken: string
  refreshToken: string
  expiresInSeconds: number
  user: UserProfile
}
