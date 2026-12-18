import js from '@eslint/js'
import { defineConfig, globalIgnores } from 'eslint/config'
import reactHooks from 'eslint-plugin-react-hooks'
import reactRefresh from 'eslint-plugin-react-refresh'
import globals from 'globals'
import tseslint from 'typescript-eslint'

// Flat config. Rule sets are the "recommended" presets only: the project is small and the goal is to catch real
// mistakes (hook misuse, unused code, unsafe TypeScript), not to enforce style. `npm run lint` passes
// --max-warnings 0, so a warning fails the run just like an error.
export default defineConfig([
  // dist and coverage are generated output
  globalIgnores(['dist', 'coverage']),
  {
    files: ['**/*.{ts,tsx}'],
    extends: [
      js.configs.recommended,
      tseslint.configs.recommended,
      // rules-of-hooks, exhaustive-deps and the React Compiler rules (set-state-in-effect, refs, purity, ...)
      reactHooks.configs.flat.recommended,
      // Fast Refresh needs component files to export only components
      reactRefresh.configs.vite,
    ],
    languageOptions: {
      ecmaVersion: 2023,
      globals: globals.browser,
    },
  },
])
