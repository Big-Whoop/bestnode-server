import { t } from './i18n';

/** The systems the client has installers for (F25), in the order the Play page lists them. */
export type ClientSystem = 'windows' | 'macos' | 'linux';

export const CLIENT_SYSTEMS: ClientSystem[] = ['windows', 'macos', 'linux'];

/** What each system downloads and how an unsigned app is opened the first time. */
export const SYSTEM_DETAILS: Record<ClientSystem, { readonly name: string; readonly files: string; readonly firstOpen: string }> = {
  windows: {
    get name() {
      return t('play.system.windows.name');
    },
    files: 'BestNode-Client-<version>.msi',
    get firstOpen() {
      return t('play.system.windows.firstOpen');
    },
  },
  macos: {
    get name() {
      return t('play.system.macos.name');
    },
    get files() {
      return t('play.system.macos.files');
    },
    get firstOpen() {
      return t('play.system.macos.firstOpen');
    },
  },
  linux: {
    get name() {
      return t('play.system.linux.name');
    },
    get files() {
      return t('play.system.linux.files');
    },
    get firstOpen() {
      return t('play.system.linux.firstOpen');
    },
  },
};

/**
 * The visitor's system from the browser's user agent; `null` on a phone or tablet, which runs no client, and when it
 * cannot be told, so that the page lists every system.
 */
export function systemOf(userAgent: string): ClientSystem | null {
  const agent = userAgent.toLowerCase();
  if (/iphone|ipad|android|mobile/.test(agent)) {
    return null;
  }
  if (agent.includes('windows')) {
    return 'windows';
  }
  if (agent.includes('mac os') || agent.includes('macintosh')) {
    return 'macos';
  }
  return agent.includes('linux') || agent.includes('x11') ? 'linux' : null;
}

/** The client's setup on this computer, with this site filled in (F25); nothing is sent to the site before Sign in. */
export function setupLink(setupUrl: string, siteUrl: string): string {
  return `${setupUrl}?server=${encodeURIComponent(siteUrl)}`;
}

/**
 * What starts the client in a container (F31): its Compose file, the start, and the line of the log with the link to
 * its page, which carries the key of this start.
 */
export function containerCommands(composeUrl: string, engine: 'docker' | 'podman'): string {
  return [
    'mkdir bestnode-client && cd bestnode-client',
    `curl -LO ${composeUrl}`,
    `${engine} compose up -d`,
    `${engine} compose logs client | grep "web UI"`,
  ].join('\n');
}
