import { screen } from '@testing-library/react'

/**
 * The clickable button with this name. A tag name can also appear as a disabled chip inside a meal card, so
 * getByRole alone would find several; this picks the one the user can actually press.
 */
export function enabledButton(name: string | RegExp): HTMLButtonElement {
  const found = screen.getAllByRole<HTMLButtonElement>('button', { name }).find((b) => !b.disabled)
  if (!found) throw new Error(`no enabled button named ${String(name)}`)
  return found
}
