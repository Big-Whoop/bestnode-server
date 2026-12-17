import { t } from '@/lib/i18n';
import { useEffect, useState } from 'react';
import { Field, input, Notice, Problem, useSubmit } from '@/components/Form';
import { Button } from '@/components/ui/button';
import { Switch } from '@/components/ui/switch';
import { pagesApi } from '@/lib/api';
import type { ContactSettings } from '@/lib/types';

/**
 * The site settings' card "Contact form" (F47): who gets the messages that visitors write through `/contact`, whether
 * guests may write, and a test message. The addresses are never shown to visitors.
 */
export function ContactCard({ onChanged }: { onChanged: () => void }) {
  const [settings, setSettings] = useState<ContactSettings | null>(null);
  const [recipients, setRecipients] = useState('');
  const [sent, setSent] = useState(false);
  const submit = useSubmit();
  const take = (saved: ContactSettings) => {
    setSettings(saved);
    setRecipients(saved.recipients.join(', '));
  };
  useEffect(() => {
    pagesApi
      .contactSettings()
      .then(take)
      .catch(() => setSettings(null));
  }, []);
  if (!settings) {
    return null;
  }
  const saved = settings.recipients.join(', ');
  return (
    <div className="flex flex-col gap-2" data-contact-settings>
      <span className="text-sm font-semibold">{t('contactCard.title')}</span>
      <span className="text-muted-foreground text-xs">{t('contactCard.text')}</span>
      {!settings.mail && <Problem text={t('contactCard.noMail')} />}
      <Problem text={submit.failure ?? submit.failed?.failure.reason} />
      {sent && <Notice>{t('contactCard.sent', { recipients: saved })}</Notice>}
      <form
        className="flex flex-col gap-2"
        onSubmit={(event) => {
          event.preventDefault();
          void submit.run(async () => {
            take(await pagesApi.saveContactSettings({ recipients }));
            onChanged();
          });
        }}
      >
        <Field label={t('contactCard.recipients')} hint={t('contactCard.recipientsHint')}>
          <input className={input} value={recipients} onChange={(e) => setRecipients(e.target.value)} />
        </Field>
        <div className="flex flex-wrap gap-2">
          <Button type="submit" variant="outline" disabled={submit.busy || recipients === saved}>
            {t('common.save')}
          </Button>
          <Button
            type="button"
            variant="ghost"
            disabled={submit.busy || saved === '' || !settings.mail}
            onClick={() =>
              void submit.run(async () => {
                setSent(false);
                await pagesApi.testContact();
                setSent(true);
              })
            }
          >
            {t('contactCard.test')}
          </Button>
        </div>
      </form>
      <Switch
        checked={settings.guests}
        label={t('contactCard.guests')}
        onCheckedChange={(checked) => void submit.run(async () => take(await pagesApi.saveContactSettings({ guests: checked })))}
      />
    </div>
  );
}
