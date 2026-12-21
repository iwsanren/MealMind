import { Navigate, Outlet, useLocation } from 'react-router-dom'
import { Button } from '../components/Button'
import { useAuth } from './authContext'
import { loginPath } from './nextPath'

/**
 * Layout route around the pages that need a login. This is for the user's convenience, not for protection: anyone
 * can change what runs in their own browser, so the backend has to check every request itself.
 */
export function RequireAuth() {
  const { status, retry } = useAuth()
  const location = useLocation()

  switch (status) {
    case 'signedIn':
      return <Outlet />
    case 'signedOut':
      return <Navigate to={loginPath(location.pathname + location.search)} replace />
    case 'restoring':
      return <p className="px-6 py-10 text-text-secondary">Checking your login...</p>
    case 'unavailable':
      return (
        <div className="flex flex-col items-start gap-3 px-6 py-10">
          <p className="text-text-secondary">Your login could not be checked. The server may be unavailable.</p>
          <Button variant="secondary" onClick={retry}>
            Try again
          </Button>
        </div>
      )
  }
}
