import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { meal } from '../../test/fixtures'
import { failWith, mockApi } from '../../test/mockApi'
import HomePage from './index'

const renderHome = () =>
  render(
    <MemoryRouter>
      <HomePage />
    </MemoryRouter>,
  )

const statOf = (label: string) => screen.getByText(label).nextElementSibling

describe('HomePage', () => {
  it('shows how many personal and public meals there are and who is signed in', async () => {
    localStorage.setItem('mealmind.userId', '4')
    mockApi({
      'GET /api/v1/meals/personal': [meal({ id: 1 }), meal({ id: 2 })],
      'GET /api/v1/meals/public': [meal({ id: 3 }), meal({ id: 4 }), meal({ id: 5 })],
    })

    renderHome()

    expect(await screen.findByText('3')).toBeInTheDocument()
    expect(statOf('Personal meals')).toHaveTextContent('2')
    expect(statOf('Public meals')).toHaveTextContent('3')
    expect(statOf('Signed in as')).toHaveTextContent('4')
  })

  it('shows a dash for the count that could not be loaded and still shows the other', async () => {
    mockApi({
      'GET /api/v1/meals/personal': failWith(500),
      'GET /api/v1/meals/public': [meal({ id: 1 })],
    })

    renderHome()

    expect(await screen.findByText('1')).toBeInTheDocument()
    expect(statOf('Personal meals')).toHaveTextContent('—')
  })

  it('links to every page of the app', () => {
    mockApi({ 'GET /api/v1/meals/personal': [], 'GET /api/v1/meals/public': [] })

    renderHome()

    const hrefs = screen.getAllByRole('link').map((a) => a.getAttribute('href'))
    expect(hrefs).toEqual(expect.arrayContaining(['/chat', '/meals/personal', '/meals/public', '/admin/traces']))
  })
})
