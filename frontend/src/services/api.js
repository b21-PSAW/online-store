const API_BASE_URL = 'http://frontend.local'
const SAFE_METHODS = new Set(['GET', 'HEAD', 'OPTIONS'])

export class ApiError extends Error {
  constructor(status, code, message) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
  }
}

function containsCharacterAtOrBelow(value, maximumCode) {
  return [...value].some(
    (character) => character.charCodeAt(0) <= maximumCode,
  )
}

function assertSafeApiPath(path) {
  if (
    typeof path !== 'string' ||
    !path.startsWith('/api/') ||
    path.includes('#') ||
    path.includes('\\') ||
    containsCharacterAtOrBelow(path, 32)
  ) {
    throw new TypeError('API path must be a safe relative path beginning with /api/.')
  }

  let parsedPath
  let decodedPath

  try {
    parsedPath = new URL(path, API_BASE_URL)
    decodedPath = decodeURIComponent(path.split('?')[0])
  } catch {
    throw new TypeError('API path must be a safe relative path beginning with /api/.')
  }

  const hasUnsafeSegment = decodedPath
    .split('/')
    .some((segment) => segment === '.' || segment === '..')

  if (
    parsedPath.origin !== API_BASE_URL ||
    !parsedPath.pathname.startsWith('/api/') ||
    !decodedPath.startsWith('/api/') ||
    decodedPath.includes('\\') ||
    containsCharacterAtOrBelow(decodedPath, 31) ||
    hasUnsafeSegment
  ) {
    throw new TypeError('API path must be a safe relative path beginning with /api/.')
  }
}

function invalidResponse(status) {
  return new ApiError(
    status,
    'INVALID_RESPONSE',
    'The Store service returned an unexpected response.',
  )
}

function isStructuredError(value) {
  return (
    value !== null &&
    typeof value === 'object' &&
    Number.isInteger(value.status) &&
    typeof value.code === 'string' &&
    value.code.length > 0 &&
    typeof value.message === 'string' &&
    value.message.length > 0
  )
}

export async function apiRequest(
  path,
  { method = 'GET', body, headers, signal } = {},
) {
  assertSafeApiPath(path)

  const normalizedMethod = method.toUpperCase()
  const requestHeaders = new Headers(headers)
  requestHeaders.set('Accept', 'application/json')

  if (!SAFE_METHODS.has(normalizedMethod)) {
    requestHeaders.set('X-Requested-With', 'XMLHttpRequest')
  }

  const requestOptions = {
    method: normalizedMethod,
    credentials: 'same-origin',
    headers: requestHeaders,
    signal,
  }

  if (body !== undefined) {
    requestHeaders.set('Content-Type', 'application/json')
    requestOptions.body = JSON.stringify(body)
  }

  let response

  try {
    response = await fetch(path, requestOptions)
  } catch {
    throw new ApiError(
      0,
      'NETWORK_ERROR',
      'Unable to reach the Store service. Please try again.',
    )
  }

  if (response.status === 204) {
    return undefined
  }

  let responseBody

  try {
    responseBody = await response.json()
  } catch {
    throw invalidResponse(response.status)
  }

  if (!response.ok) {
    if (!isStructuredError(responseBody)) {
      throw invalidResponse(response.status)
    }

    throw new ApiError(
      responseBody.status,
      responseBody.code,
      responseBody.message,
    )
  }

  return responseBody
}
