import '@testing-library/jest-dom/vitest'
import { cleanup } from '@testing-library/react'
import { afterEach } from 'vitest'

afterEach(() => {
  // globals are off, so Testing Library cannot register its own cleanup
  cleanup()
  localStorage.clear()
  sessionStorage.clear()
})
