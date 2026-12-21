import type { ReactNode } from 'react'
import { AuthContext, type AuthContextValue } from '../auth/authContext'
import { TEST_USER } from './fixtures'

const unused = () => {
  throw new Error('not expected in this test')
}
const actions: Pick<AuthContextValue, 'signIn' | 'signUp' | 'signOut' | 'retry'> = {
  signIn: unused,
  signUp: unused,
  signOut: unused,
  retry: unused,
}

/** Render wrapper: the component sees TEST_USER as signed in, without any login request. */
export function SignedIn({ children }: { children: ReactNode }) {
  return (
    <AuthContext.Provider value={{ status: 'signedIn', user: TEST_USER, ...actions }}>{children}</AuthContext.Provider>
  )
}

/** Render wrapper: nobody is signed in. */
export function SignedOut({ children }: { children: ReactNode }) {
  return <AuthContext.Provider value={{ status: 'signedOut', user: null, ...actions }}>{children}</AuthContext.Provider>
}
