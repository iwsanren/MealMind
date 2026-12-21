import { render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { SignedIn, SignedOut } from '../../test/auth'
import { TEST_USER } from '../../test/fixtures'
import { AppShell } from './AppShell'

function renderAt(path: string, Auth = SignedIn) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Auth>
        <Routes>
          <Route element={<AppShell />}>
            <Route path="/" element={<p>home page</p>} />
            <Route path="/chat" element={<p>chat page</p>} />
            <Route path="/login" element={<p>login page</p>} />
          </Route>
        </Routes>
      </Auth>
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

  it('renders the current page and who is signed in', () => {
    renderAt('/chat')

    expect(screen.getByText('chat page')).toBeInTheDocument()
    expect(screen.getByText(TEST_USER.email)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Log out' })).toBeInTheDocument()
  })

  it('offers a visitor the login with the way back, but not on the login page itself', () => {
    const { unmount } = renderAt('/', SignedOut)
    expect(screen.getByRole('link', { name: 'Log in' })).toHaveAttribute('href', '/login?next=%2F')
    expect(screen.queryByRole('button', { name: 'Log out' })).not.toBeInTheDocument()
    unmount()

    renderAt('/login', SignedOut)
    expect(screen.queryByRole('link', { name: 'Log in' })).not.toBeInTheDocument()
  })

  it('has no field to type in a user id', () => {
    renderAt('/chat')
    expect(screen.queryByRole('spinbutton')).not.toBeInTheDocument()
    expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
  })

  it('marks only the current page as active', () => {
    renderAt('/chat')

    expect(screen.getByRole('link', { name: 'Chat' })).toHaveAttribute('aria-current', 'page')
    expect(screen.getByRole('link', { name: 'Home' })).not.toHaveAttribute('aria-current')
  })
})
