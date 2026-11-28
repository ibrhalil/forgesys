import { create } from 'zustand';

export type ThemePreference = 'system' | 'light' | 'dark';

const STORAGE_KEY = 'sf_theme';

function resolveInitialTheme(): ThemePreference {
  const stored = localStorage.getItem(STORAGE_KEY);
  return stored === 'light' || stored === 'dark' ? stored : 'system';
}

/**
 * `system` leaves `data-theme` off so the `prefers-color-scheme` CSS decides — no light
 * flash on load for dark-OS users; an explicit choice forces either side.
 */
export function applyTheme(theme: ThemePreference): void {
  if (theme === 'system') delete document.documentElement.dataset.theme;
  else document.documentElement.dataset.theme = theme;
}

interface ThemeState {
  theme: ThemePreference;
  setTheme: (theme: ThemePreference) => void;
}

/** Color theme preference (K-54 amend). Persisted in localStorage; default follows the OS. */
export const useThemeStore = create<ThemeState>((set) => ({
  theme: resolveInitialTheme(),

  setTheme: (theme) => {
    if (theme === 'system') localStorage.removeItem(STORAGE_KEY);
    else localStorage.setItem(STORAGE_KEY, theme);
    applyTheme(theme);
    set({ theme });
  },
}));
