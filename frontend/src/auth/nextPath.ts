/** The login address that leads back to `path` afterwards. */
export function loginPath(path: string): string {
  return `/login?next=${encodeURIComponent(path)}`
}

/**
 * Where to go after the login. `next` comes from the address bar, so anyone can put anything there in a link they
 * send around. Only a path inside this app is accepted (no "open redirect"); everything else leads to the home page.
 *
 * The browser's own URL parser decides, because it knows the odd spellings that still mean another site, such as
 * "//evil.example", "/\evil.example" or a tab between the slashes. The parsed path is checked once more, since
 * "/.//evil.example" is on this site but turns into "//evil.example".
 */
export function safeNextPath(next: string | null): string {
  if (!next?.startsWith('/')) return '/'
  let url: URL
  try {
    url = new URL(next, window.location.origin)
  } catch {
    return '/'
  }
  if (url.origin !== window.location.origin || url.pathname.startsWith('//') || url.pathname === '/login') return '/'
  return url.pathname + url.search + url.hash
}
