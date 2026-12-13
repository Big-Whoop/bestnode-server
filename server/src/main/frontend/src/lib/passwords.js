export const PASSWORD_RULES = [
    { label: 'at least 12 characters', met: (password) => [...password].length >= 12 },
    { label: 'an upper-case and a lower-case letter', met: (password) => /\p{Lu}/u.test(password) && /\p{Ll}/u.test(password) },
    { label: 'a digit', met: (password) => /\p{Nd}/u.test(password) },
    { label: 'another character', met: (password) => /[^\p{L}\p{Nd}]/u.test(password) },
];
/** Whether a password meets every rule the form shows; the server checks the rest (username, e-mail, leaks). */
export function passwordOk(password) {
    return [...password].length <= 128 && PASSWORD_RULES.every((rule) => rule.met(password));
}
/** The token and the extra parameters of a mail link's fragment, `#token=...&connect=...`. */
export function fragmentOf(hash) {
    const result = {};
    for (const part of hash.replace(/^#/, '').split('&')) {
        const [key, ...value] = part.split('=');
        if (key) {
            result[decodeURIComponent(key)] = decodeURIComponent(value.join('='));
        }
    }
    return result;
}
