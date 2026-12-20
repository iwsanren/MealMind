import { render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { AppShell } from './AppShell'

function renderAt(path: string) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route element={<AppShell />}>
          <Route path="/" element={<p>home page</p>} />
          <Route path="/chat" element={<p>chat page</p>} />
        </Route>
      </Routes>
    </MemoryRouter>,
  )
}

describe('AppShell', () => {
  it('has a link for every page in the navigation', () => {
    renderAt('/')

    const nav = screen.getByRole('navigation')
    const links = Array.from(nav.querySelectorAll('a')).map((a) => [a.textContent, a.getAttribute('href')])
    expect(links).toEqual([
      ['Home', '/'],
      ['Chat', '/chat'],
      ['Personal Meals', '/meals/personal'],
      ['Public Meals', '/meals/public'],
      ['Trace', '/admin/traces'],
      ['Evaluations', '/admin/evaluations'],
    ])
  })

  it('renders the current page and the user id field', () => {
    renderAt('/chat')

    expect(screen.getByText('chat page')).toBeInTheDocument()
    expect(screen.getByLabelText('User ID')).toBeInTheDocument()
  })

  it('marks only the current page as active', () => {
    renderAt('/chat')

    expect(screen.getByRole('link', { name: 'Chat' })).toHaveAttribute('aria-current', 'page')
    expect(screen.getByRole('link', { name: 'Home' })).not.toHaveAttribute('aria-current')
  })
})
