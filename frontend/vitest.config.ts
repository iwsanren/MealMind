import { defineConfig, mergeConfig } from 'vitest/config'
import viteConfig from './vite.config.ts'

// Test-only settings live here so vite.config.ts stays the dev/build config (proxy, polling).
export default mergeConfig(
  viteConfig,
  defineConfig({
    test: {
      environment: 'jsdom',
      setupFiles: ['./src/test/setup.ts'],
      // Tests import describe/it/expect explicitly instead of relying on globals.
      globals: false,
      // A mock or a stubbed global never leaks into the next test.
      restoreMocks: true,
      unstubGlobals: true,
      coverage: {
        provider: 'v8',
        // Count every source file, also the ones no test imports (they show up as 0%).
        include: ['src/**/*.{ts,tsx}'],
        exclude: [
          'src/main.tsx',
          'src/test/**',
          'src/**/*.test.{ts,tsx}',
          // Pure type declarations: nothing to execute.
          'src/types/evaluation.ts',
          'src/types/trace.ts',
          'src/types/feedback.ts',
        ],
        reporter: ['text', 'html'],
        // Lines: the project target (to be confirmed with the teacher, Q1). Branches: measured, with headroom.
        thresholds: {
          lines: 80,
          branches: 85,
        },
      },
    },
  }),
)
