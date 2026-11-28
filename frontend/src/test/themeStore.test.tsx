import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ThemeToggle } from '../components/ThemeToggle';
import { useThemeStore } from '../store/themeStore';
import { useLocaleStore } from '../store/localeStore';

/**
 * Theme preference (K-54 amend): `system` = no data-theme attribute (the
 * prefers-color-scheme CSS decides); light/dark force the attribute and persist.
 */
describe('theme preference', () => {
  beforeEach(() => {
    useLocaleStore.setState({ locale: 'en' });
    useThemeStore.getState().setTheme('system');
  });
  afterEach(() => {
    useThemeStore.getState().setTheme('system');
    localStorage.clear();
  });

  it('forces dark/light via data-theme and persists the choice', () => {
    useThemeStore.getState().setTheme('dark');
    expect(document.documentElement.dataset.theme).toBe('dark');
    expect(localStorage.getItem('sf_theme')).toBe('dark');

    useThemeStore.getState().setTheme('light');
    expect(document.documentElement.dataset.theme).toBe('light');
  });

  it('system removes the attribute and the stored override', () => {
    useThemeStore.getState().setTheme('dark');
    useThemeStore.getState().setTheme('system');
    expect(document.documentElement.hasAttribute('data-theme')).toBe(false);
    expect(localStorage.getItem('sf_theme')).toBeNull();
  });

  it('ThemeToggle marks the active option and switches on click', async () => {
    const user = userEvent.setup();
    render(<ThemeToggle />);

    expect(screen.getByRole('button', { name: 'System' })).toHaveAttribute('aria-pressed', 'true');
    await user.click(screen.getByRole('button', { name: 'Dark' }));
    expect(screen.getByRole('button', { name: 'Dark' })).toHaveAttribute('aria-pressed', 'true');
    expect(document.documentElement.dataset.theme).toBe('dark');
  });
});
