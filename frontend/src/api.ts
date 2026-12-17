import axios from 'axios'

export const api = axios.create({
  baseURL: '/api',
  withCredentials: true,
})

api.interceptors.request.use((config) => {
  const isPublicAuthRequest = config.url?.startsWith('/public/') ?? false
  if (isPublicAuthRequest) {
    delete config.headers.Authorization
  } else {
    const token = localStorage.getItem('labcare_token')
    if (token) config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

let refreshPromise: Promise<string | null> | null = null

async function refreshAccessToken(): Promise<string | null> {
  if (refreshPromise) return refreshPromise
  refreshPromise = (async () => {
    const refreshToken = localStorage.getItem('labcare_refresh')
    if (!refreshToken) return null
    try {
      const { data } = await api.post('/public/refresh', { refreshToken })
      localStorage.setItem('labcare_token', data.token)
      if (data.refreshToken) localStorage.setItem('labcare_refresh', data.refreshToken)
      return data.token as string
    } catch {
      localStorage.removeItem('labcare_token')
      localStorage.removeItem('labcare_refresh')
      if (window.location.pathname !== '/login') window.location.assign('/login')
      return null
    } finally {
      refreshPromise = null
    }
  })()
  return refreshPromise
}

api.interceptors.response.use(
  response => response,
  async error => {
    const original = error.config
    if (
      error.response?.status === 401 &&
      original &&
      !original._retry &&
      !original.url?.startsWith('/public/')
    ) {
      original._retry = true
      const token = await refreshAccessToken()
      if (token) {
        original.headers = original.headers ?? {}
        original.headers.Authorization = `Bearer ${token}`
        return api(original)
      }
    }
    return Promise.reject(error)
  }
)

export async function login(email: string, password: string) {
  const { data } = await api.post('/public/login', { email, password })
  localStorage.setItem('labcare_token', data.token)
  localStorage.setItem('labcare_refresh', data.refreshToken)
  localStorage.setItem('labcare_role', data.role)
  localStorage.setItem('labcare_name', data.name)
  return data
}

export async function register(input: {
  laboratoryName: string
  branchName: string
  ownerName: string
  email: string
  password: string
  phone?: string
}) {
  const { data } = await api.post('/public/register', input)
  localStorage.setItem('labcare_token', data.token)
  localStorage.setItem('labcare_refresh', data.refreshToken)
  localStorage.setItem('labcare_role', 'Laboratory Owner')
  localStorage.setItem('labcare_name', input.ownerName)
  return data
}
