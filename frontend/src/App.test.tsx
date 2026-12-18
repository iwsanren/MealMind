import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import App from './App'
import { SLOT_OPTIONS } from './test/fixtures'
import { mockApi } from './test/mockApi'

// App uses BrowserRouter, so each test moves the (jsdom) address bar before rendering.
function openAt(path: string) {
  window.history.pushState({}, '', path)
  mockApi({
    'GET /api/v1/slot-options': SLOT_OPTIONS,
    'GET /api/v1/meals/public': [],
    'GET /api/v1/meals/personal': [],
    'GET /api/v1/evaluations': [],
  })
  render(<App />)
}

describe('App routes', () => {
  it.each([
    ['/', 'Decide what to eat, without the back-and-forth.'],
    ['/chat', 'Ask for a meal recommendation.'],
    ['/meals/personal', 'Manage the meals you actually eat.'],
    ['/meals/public', 'Browse shared meals and filter by tag.'],
    ['/admin/traces', 'Inspect request traces and label expected answers.'],
    ['/admin/evaluations', /How a single model call, a verified call and the agent compare/],
  ])('shows the right page at %s', async (path, text) => {
    openAt(path)

    expect(await screen.findByText(text)).toBeInTheDocument()
    expect(screen.getByRole('navigation')).toBeInTheDocument()
  })
})
