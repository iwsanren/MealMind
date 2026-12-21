import { Link, useLocation } from 'react-router-dom'
import { useAuth } from '../../auth/authContext'
import { loginPath } from '../../auth/nextPath'
import { Button } from '../Button'
import { buttonClassName } from '../buttonClassName'

/** Right end of the header: who is signed in, and the way in or out. */
export function AccountMenu() {
  const { status, user, signOut } = useAuth()
  const { pathname, search } = useLocation()

  if (status === 'signedIn') {
    return (
      <div className="flex items-center gap-3 text-[13px] text-text-secondary">
        <span className="max-w-[180px] truncate" title={user.email}>
          {user.email}
        </span>
        <Button variant="ghost" className="shrink-0 whitespace-nowrap" onClick={signOut}>
          Log out
        </Button>
      </div>
    )
  }
  if (status === 'signedOut' && pathname !== '/login') {
    return (
      <Link to={loginPath(pathname + search)} className={buttonClassName('ghost', 'shrink-0 whitespace-nowrap')}>
        Log in
      </Link>
    )
  }
  return null
}
