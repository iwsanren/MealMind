import { describe, expect, it } from 'vitest'
import { loginPath, safeNextPath } from './nextPath'

describe('safeNextPath', () => {
  it.each(['/chat', '/meals/public?mood=Happy&x=1', '/admin/traces#row'])('accepts %s', (path) => {
    expect(safeNextPath(path)).toBe(path)
  })

  it.each([
    [null],
    [''],
    ['chat'],
    ['https://evil.example/chat'],
    ['//evil.example'],
    ['/\\evil.example'],
    ['/\t/evil.example'],
    ['\\\\evil.example'],
    ['/.//evil.example'],
    ['javascript:alert(1)'],
    ['//'],
    ['/login'],
    ['/login?next=/chat'],
  ])('sends %j to the home page', (next) => {
    expect(safeNextPath(next)).toBe('/')
  })

  it('survives the round trip through the login address', () => {
    const path = '/admin/traces?session=a&b=c%20d'
    const next = new URL(loginPath(path), 'http://localhost').searchParams.get('next')
    expect(safeNextPath(next)).toBe(path)
  })
})
