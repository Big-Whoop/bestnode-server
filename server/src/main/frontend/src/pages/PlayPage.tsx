import { t } from '@/lib/i18n';
import { Rich } from '@/components/Rich';
import { useState } from "react";
import { Card, CardContent, CardHeader } from "@/components/ui/card";
import {
  CLIENT_SYSTEMS,
  containerCommands,
  setupLink,
  SYSTEM_DETAILS,
  systemOf,
  type ClientSystem,
} from "@/lib/play";
import { useSession } from "@/lib/session";

/** A link that looks like the primary button. */
const buttonLink =
  "inline-flex h-8 items-center justify-center rounded-md bg-primary px-3 text-sm font-medium text-primary-foreground hover:bg-primary/90";

function Download({
  system,
  url,
  first,
}: {
  system: ClientSystem;
  url: string;
  first: boolean;
}) {
  const details = SYSTEM_DETAILS[system];
  return (
    <div className="flex flex-col gap-1.5">
      <div className="flex flex-wrap items-center gap-3">
        {first ? (
          <a href={url} target="_blank" rel="noreferrer" className={buttonLink}>
            {t('playPage.downloadsFor', { system: details.name })}
          </a>
        ) : (
          <a
            href={url}
            target="_blank"
            rel="noreferrer"
            className="font-medium underline"
          >
            {details.name}
          </a>
        )}
        <span className="text-muted-foreground text-xs">{details.files}</span>
      </div>
      <p className="text-muted-foreground text-sm">{details.firstOpen}</p>
    </div>
  );
}

/** "Play with your engines" (F25): download the client, start it, set it up for this site. */
export function PlayPage() {
  const { site } = useSession();
  const [others, setOthers] = useState(false);
  const [container, setContainer] = useState(false);
  const [engine, setEngine] = useState<"docker" | "podman">("docker");
  if (!site) {
    return null;
  }
  const mine = systemOf(navigator.userAgent);
  const step = (number: number, title: string) => (
    <h2 className="font-semibold">
      <span className="text-muted-foreground mr-2">{number}.</span>
      {title}
    </h2>
  );
  return (
    <Card className="mx-auto max-w-3xl">
      {/* no title: the menu says which page this is */}
      <CardHeader className="flex-col items-start gap-1">
        <p className="text-muted-foreground text-sm">
          {t('playPage.intro')}
        </p>
      </CardHeader>
      <CardContent className="flex flex-col gap-6 py-4">
        <section className="flex flex-col gap-3">
          {step(1, t('playPage.step1'))}
          {mine && (
            <Download system={mine} url={site.clientDownloadUrl} first />
          )}
          {mine && (
            <button
              type="button"
              className="text-muted-foreground self-start text-sm hover:underline"
              onClick={() => setOthers(!others)}
              aria-expanded={others}
            >
              {t('playPage.others')} {others ? "▴" : "▾"}
            </button>
          )}
          {(others || !mine) &&
            CLIENT_SYSTEMS.filter((system) => system !== mine).map((system) => (
              <Download
                key={system}
                system={system}
                url={site.clientDownloadUrl}
                first={false}
              />
            ))}
        </section>
        <section className="flex flex-col gap-2">
          {step(2, t('playPage.step2'))}
          <p className="text-sm">
            {t('playPage.start')}
          </p>
        </section>
        <section className="flex flex-col gap-2">
          {step(3, t('playPage.step3'))}
          <a
            href={setupLink(site.clientSetupUrl, site.siteUrl)}
            className={`${buttonLink} self-start`}
          >
            {t('playPage.setup')}
          </a>
          <p className="text-muted-foreground text-sm">
            {t('playPage.setupHint')}
          </p>
        </section>
        {/* F31: the same client in a container, for those who would rather not install it */}
        <section className="border-border flex flex-col gap-2 border-t pt-4">
          <button
            type="button"
            className="text-muted-foreground self-start text-sm hover:underline"
            onClick={() => setContainer(!container)}
            aria-expanded={container}
          >
            {t('playPage.container')} {container ? "▴" : "▾"}
          </button>
          {container && (
            <>
              <p className="text-sm">
                {t('playPage.containerText')}
              </p>
              <div className="flex gap-3 text-sm">
                {(["docker", "podman"] as const).map((each) => (
                  <label key={each} className="flex items-center gap-1.5">
                    <input
                      type="radio"
                      name="engine"
                      checked={engine === each}
                      onChange={() => setEngine(each)}
                    />
                    {each === "docker" ? "Docker" : "Podman"}
                  </label>
                ))}
              </div>
              <pre
                className="bg-background border-border overflow-x-auto rounded border px-3 py-2 font-mono text-xs"
                data-testid="container-commands"
              >
                {containerCommands(site.clientComposeUrl, engine)}
              </pre>
              <p className="text-muted-foreground text-sm">
                <Rich
                  k="playPage.containerAfter"
                  tags={{
                    link: (text) => (
                      <a className="underline" href={site.clientContainerDocsUrl} target="_blank" rel="noreferrer">
                        {text}
                      </a>
                    ),
                  }}
                />
              </p>
            </>
          )}
        </section>
      </CardContent>
    </Card>
  );
}
