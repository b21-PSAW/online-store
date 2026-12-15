import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError, apiRequest } from './api.js'

function jsonResponse(body, { status = 200, ok = status < 400 } = {}) {
  return {
    ok,
    status,
    json: vi.fn().mockResolvedValue(body),
  }
}

function requestHeaders() {
  const [, options] = fetch.mock.calls[0]
  return options.headers
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('apiRequest', () => {
  it('returns JSON from a successful GET request', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(jsonResponse([{ id: 1, name: 'Book' }])),
    )

    await expect(apiRequest('/api/products')).resolves.toEqual([
      { id: 1, name: 'Book' },
    ])
    expect(fetch).toHaveBeenCalledWith(
      '/api/products',
      expect.objectContaining({ method: 'GET' }),
    )
    expect(requestHeaders().get('Accept')).toBe('application/json')
  })

  it('sends a POST body with the expected JSON and request headers', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(jsonResponse({ id: 42 }, { status: 201 })),
    )

    await apiRequest('/api/orders', {
      method: 'POST',
      body: { productId: 7, quantity: 2 },
    })

    expect(fetch).toHaveBeenCalledWith(
      '/api/orders',
      expect.objectContaining({
        method: 'POST',
        body: JSON.stringify({ productId: 7, quantity: 2 }),
      }),
    )
    expect(requestHeaders().get('Content-Type')).toBe('application/json')
    expect(requestHeaders().get('X-Requested-With')).toBe('XMLHttpRequest')
  })

  it('uses same-origin credentials', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(jsonResponse({ authenticated: false })),
    )

    await apiRequest('/api/auth/me')

    expect(fetch).toHaveBeenCalledWith(
      '/api/auth/me',
      expect.objectContaining({ credentials: 'same-origin' }),
    )
  })

  it('returns undefined for 204 No Content', async () => {
    const response = {
      ok: true,
      status: 204,
      json: vi.fn(),
    }
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(response))

    await expect(
      apiRequest('/api/orders/42/cancel', { method: 'POST' }),
    ).resolves.toBeUndefined()
    expect(response.json).not.toHaveBeenCalled()
  })

  it('maps a structured backend error to ApiError', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        jsonResponse(
          {
            status: 409,
            code: 'ORDER_CONFLICT',
            message: 'Order could not be placed due to concurrent stock updates.',
          },
          { status: 409, ok: false },
        ),
      ),
    )

    await expect(apiRequest('/api/orders')).rejects.toMatchObject({
      name: 'ApiError',
      status: 409,
      code: 'ORDER_CONFLICT',
      message: 'Order could not be placed due to concurrent stock updates.',
    })
  })

  it('maps a fetch failure to NETWORK_ERROR', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('fetch failed')))

    await expect(apiRequest('/api/products')).rejects.toEqual(
      new ApiError(
        0,
        'NETWORK_ERROR',
        'Unable to reach the Store service. Please try again.',
      ),
    )
  })

  it('maps a non-JSON 502 proxy response to INVALID_RESPONSE', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: false,
        status: 502,
        json: vi.fn().mockRejectedValue(new SyntaxError('Unexpected token <')),
      }),
    )

    await expect(apiRequest('/api/products')).rejects.toMatchObject({
      status: 502,
      code: 'INVALID_RESPONSE',
      message: 'The Store service returned an unexpected response.',
    })
  })

  it('maps malformed JSON error data to INVALID_RESPONSE', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue(
        jsonResponse(
          { error: '<html>internal stack trace</html>' },
          { status: 500, ok: false },
        ),
      ),
    )

    await expect(apiRequest('/api/orders')).rejects.toMatchObject({
      status: 500,
      code: 'INVALID_RESPONSE',
      message: 'The Store service returned an unexpected response.',
    })
  })

  it.each([
    'https://example.com/api/products',
    '//example.com/api/products',
    '/api/../admin',
    '/api/%2e%2e/admin',
    '/api/products\\details',
    '/products',
  ])('rejects unsafe path %s before calling fetch', async (path) => {
    vi.stubGlobal('fetch', vi.fn())

    await expect(apiRequest(path)).rejects.toThrow(TypeError)
    expect(fetch).not.toHaveBeenCalled()
  })
})
