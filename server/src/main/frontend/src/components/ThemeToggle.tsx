import { t } from '@/lib/i18n';
import { cn } from '@/lib/utils';
import { chooseTheme, type ThemeChoice, useTheme } from '@/lib/theme';

const ICON = 'h-4 w-4 fill-none stroke-current stroke-2 [stroke-linecap:round] [stroke-linejoin:round]';

function Sun() {
  return (
    <svg viewBox="0 0 24 24" className={ICON} aria-hidden="true">
      <circle cx="12" cy="12" r="4" />
      <path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4" />
    </svg>
  );
}

function Screen() {
  return (
    <svg viewBox="0 0 24 24" className={ICON} aria-hidden="true">
      <rect x="3" y="4" width="18" height="12" rx="2" />
      <path d="M8 20h8M12 16v4" />
    </svg>
  );
}

function Moon() {
  return (
    <svg viewBox="0 0 24 24" className={ICON} aria-hidden="true">
      <path d="M20 14.5A8 8 0 0 1 9.5 4a8 8 0 1 0 10.5 10.5z" />
    </svg>
  );
}

const CHOICES: { value: ThemeChoice; readonly label: string; icon: () => React.ReactNode }[] = [
  { value: 'light', get label() { return t('theme.light'); }, icon: Sun },
  { value: 'system', get label() { return t('theme.system'); }, icon: Screen },
  { value: 'dark', get label() { return t('theme.dark'); }, icon: Moon },
];

/** Light, the system's or dark theme, chosen in the header and kept in this browser (theme.ts). */
export function ThemeToggle() {
  const { choice } = useTheme();
  return (
    <div role="group" aria-label={t('theme.label')} className="inline-flex rounded-md border border-border p-0.5">
      {CHOICES.map(({ value, label, icon: Icon }) => {
        const chosen = value === choice;
        return (
          <button
            key={value}
            type="button"
            aria-pressed={chosen}
            aria-label={label}
            title={`Theme: ${label.toLowerCase()}`}
            onClick={() => chooseTheme(value)}
            className={cn(
              'rounded p-1 transition-colors focus-visible:ring-ring focus-visible:outline-none focus-visible:ring-2',
              chosen ? 'bg-card text-brand' : 'text-muted-foreground hover:text-foreground',
            )}
          >
            <Icon />
          </button>
        );
      })}
    </div>
  );
}
