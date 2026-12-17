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
      <span className="text-sm font-semibold">Contact form</span>
      <span className="text-muted-foreground text-xs">
        Visitors write to you through the form at /contact; the message comes by mail with their address to reply to.
        These addresses are never shown to them. Without an address the form is off.
      </span>
      {!settings.mail && <Problem text="This server sends no mail (spring.mail.host is not set), so the form stays off." />}
      <Problem text={submit.failure ?? submit.failed?.failure.reason} />
      {sent && <Notice>A test message went to {saved}.</Notice>}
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
        <Field label="Recipients" hint="Up to 5 e-mail addresses, separated by commas.">
          <input className={input} value={recipients} onChange={(e) => setRecipients(e.target.value)} />
        </Field>
        <div className="flex flex-wrap gap-2">
          <Button type="submit" variant="outline" disabled={submit.busy || recipients === saved}>
            Save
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
            Send test message
          </Button>
        </div>
      </form>
      <Switch
        checked={settings.guests}
        label="Guests may write"
        onCheckedChange={(checked) => void submit.run(async () => take(await pagesApi.saveContactSettings({ guests: checked })))}
      />
    </div>
  );
}
