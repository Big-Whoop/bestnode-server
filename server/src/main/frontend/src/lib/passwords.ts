import { t } from './i18n';

/** The four rules the form ticks off while typing, as the server checks them (F05). */
export interface PasswordRule {
  readonly label: string;
  met: (password: string) => boolean;
}

export const PASSWORD_RULES: PasswordRule[] = [
  { get label() { return t('password.rule.length'); }, met: (password) => [...password].length >= 12 },
  { get label() { return t('password.rule.cases'); }, met: (password) => /\p{Lu}/u.test(password) && /\p{Ll}/u.test(password) },
  { get label() { return t('password.rule.digit'); }, met: (password) => /\p{Nd}/u.test(password) },
  { get label() { return t('password.rule.other'); }, met: (password) => /[^\p{L}\p{Nd}]/u.test(password) },
];

/** Whether a password meets every rule the form shows; the server checks the rest (username, e-mail, leaks). */
export function passwordOk(password: string): boolean {
  return [...password].length <= 128 && PASSWORD_RULES.every((rule) => rule.met(password));
}

/** The token and the extra parameters of a mail link's fragment, `#token=...&connect=...`. */
export function fragmentOf(hash: string): Record<string, string> {
  const result: Record<string, string> = {};
  for (const part of hash.replace(/^#/, '').split('&')) {
    const [key, ...value] = part.split('=');
    if (key) {
      result[decodeURIComponent(key)] = decodeURIComponent(value.join('='));
    }
  }
  return result;
}
