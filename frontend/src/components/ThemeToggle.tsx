import type { IconType } from 'react-icons';
import { LuMonitor, LuMoon, LuSun } from 'react-icons/lu';
import { useThemeStore, type ThemePreference } from '../store/themeStore';
import { useT } from '../lib/i18n';
import { cn } from '../lib/cn';

const OPTIONS: { value: ThemePreference; icon: IconType; label: 'theme.system' | 'theme.light' | 'theme.dark' }[] = [
  { value: 'system', icon: LuMonitor, label: 'theme.system' },
  { value: 'light', icon: LuSun, label: 'theme.light' },
  { value: 'dark', icon: LuMoon, label: 'theme.dark' },
];

/** Segmented system/light/dark switch; sits under LanguageToggle in the shell footers. */
export function ThemeToggle() {
  const theme = useThemeStore((s) => s.theme);
  const setTheme = useThemeStore((s) => s.setTheme);
  const { t } = useT();

  return (
    <div role="group" aria-label={t('nav.theme')} className="flex overflow-hidden rounded-md border border-glass">
      {OPTIONS.map(({ value, icon: Icon, label }) => (
        <button
          key={value}
          type="button"
          onClick={() => setTheme(value)}
          aria-pressed={theme === value}
          aria-label={t(label)}
          title={t(label)}
          className={cn(
            'px-2 py-1 transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-accent/60',
            theme === value ? 'bg-accent/10 text-accent' : 'text-muted hover:text-accent',
          )}
        >
          <Icon className="h-3.5 w-3.5" aria-hidden />
        </button>
      ))}
    </div>
  );
}
