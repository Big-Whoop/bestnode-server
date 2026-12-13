import { useEffect, useState, type ReactNode } from 'react';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { RequestFailed } from '@/lib/api';
import { PASSWORD_RULES } from '@/lib/passwords';
import { navigate } from '@/lib/router';
import { cn } from '@/lib/utils';

export const input =
  'h-8 w-full rounded-md border border-border bg-background px-2 text-sm focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring';

export function Field({ label, problem, hint, children }: { label: string; problem?: string; hint?: ReactNode; children: ReactNode }) {
  return (
    <label className="flex flex-col gap-1 text-sm">
      <span className="font-medium">{label}</span>
      {children}
      {problem ? (
        <span className="text-xs text-red-700 dark:text-red-400">{problem}</span>
      ) : (
        hint && <span className="text-muted-foreground text-xs">{hint}</span>
      )}
    </label>
  );
}

/** A small page with a title, for the account pages. */
export function Panel({ title, children, className }: { title: string; children: ReactNode; className?: string }) {
  return (
    <Card className={cn('mx-auto max-w-md', className)}>
      <CardHeader>
        <h1 className="font-semibold">{title}</h1>
      </CardHeader>
      <CardContent className="flex flex-col gap-3 py-3">{children}</CardContent>
    </Card>
  );
}

export function Problem({ text }: { text: string | null | undefined }) {
  return text ? <p className="rounded-md bg-red-600/10 px-3 py-2 text-sm text-red-700 dark:text-red-400">{text}</p> : null;
}

export function Notice({ children }: { children: ReactNode }) {
  return <p className="rounded-md bg-green-600/10 px-3 py-2 text-sm text-green-800 dark:text-green-300">{children}</p>;
}

/** A new password with the four rules, ticked off while typing. */
export function NewPassword({
  value,
  onChange,
  problem,
  label = 'Password',
}: {
  value: string;
  onChange: (value: string) => void;
  problem?: string;
  label?: string;
}) {
  return (
    <Field label={label} problem={problem}>
      <input className={input} type="password" autoComplete="new-password" value={value} onChange={(e) => onChange(e.target.value)} />
      <ul className="text-xs">
        {PASSWORD_RULES.map((rule) => {
          const met = rule.met(value);
          return (
            <li key={rule.label} className={met ? 'text-green-700 dark:text-green-400' : 'text-muted-foreground'}>
              {met ? '✓' : '○'} {rule.label}
            </li>
          );
        })}
      </ul>
    </Field>
  );
}

/** Runs a request, keeping what failed: problems by field, or one message. */
export function useSubmit(): {
  busy: boolean;
  failure: string | null;
  problems: Record<string, string>;
  failed: RequestFailed | null;
  run: (action: () => Promise<unknown>) => Promise<boolean>;
} {
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState<RequestFailed | null>(null);
  const [failure, setFailure] = useState<string | null>(null);
  const run = async (action: () => Promise<unknown>) => {
    setBusy(true);
    setFailed(null);
    setFailure(null);
    try {
      await action();
      return true;
    } catch (error) {
      if (error instanceof RequestFailed) {
        setFailed(error);
      } else {
        setFailure((error as Error).message);
      }
      return false;
    } finally {
      setBusy(false);
    }
  };
  const field = failed?.failure.field;
  const problems: Record<string, string> = field ? { [field]: failed.failure.reason } : {};
  return { busy, failed, problems, failure: failure ?? (failed && !field ? failed.failure.reason : null), run };
}

/** Goes to another page once rendered. */
export function Redirect({ to }: { to: string }) {
  useEffect(() => navigate(to), [to]);
  return null;
}
