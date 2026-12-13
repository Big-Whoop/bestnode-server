import { useEffect, useReducer, useState } from 'react';
import { initialState, reduce } from './gameState';
import { initialTournamentState, reduceTournament } from './tournamentState';
/** `GET /api/games` with a status; the list page calls it again every 10 s. */
export async function fetchGames(status, size = 50) {
    const response = await fetch(`/api/games?status=${status}&size=${size}`);
    if (!response.ok) {
        throw new Error(`The server answered ${response.status}`);
    }
    return response.json();
}
/** The games list, refreshed every `intervalMs`. */
export function useGames(intervalMs = 10_000) {
    const [state, setState] = useState({
        running: [],
        finished: [],
        error: null,
    });
    useEffect(() => {
        let active = true;
        const load = () => Promise.all([fetchGames('running'), fetchGames('finished')])
            .then(([running, finished]) => active && setState({ running, finished, error: null }))
            .catch((error) => active && setState((previous) => ({ ...previous, error: error.message })));
        load();
        const timer = window.setInterval(load, intervalMs);
        return () => {
            active = false;
            window.clearInterval(timer);
        };
    }, [intervalMs]);
    return state;
}
/** What a page says when its stream fails at once: a 404, since what a viewer may not see does not exist for them (F05). */
const NOT_VISIBLE = 'Not found: it does not exist, or you may not see it. Signing in may help.';
/** Follows a game over SSE; `EventSource` reconnects by itself and gets a new snapshot. Closes when it ends. */
export function useGameStream(id) {
    const [state, dispatch] = useReducer(reduce, initialState);
    useEffect(() => {
        let ended = false;
        const source = new EventSource(`/api/games/${encodeURIComponent(id)}/events?viewer=${viewerId()}`);
        const on = (type, handle) => source.addEventListener(type, (event) => handle(JSON.parse(event.data)));
        let seen = false;
        on('snapshot', (view) => {
            seen = true;
            dispatch({ type: 'snapshot', view, at: performance.now() });
            if (view.status === 'finished') {
                ended = true;
                source.close();
            }
        });
        on('move', (move) => dispatch({ type: 'move', move }));
        on('clocks', (clocks) => dispatch({ type: 'clocks', clocks, at: performance.now() }));
        on('pv', (analysis) => dispatch({ type: 'pv', analysis }));
        on('ponder', (ponder) => dispatch({ type: 'ponder', ponder }));
        on('away', (away) => dispatch({ type: 'away', away }));
        on('back', (back) => dispatch({ type: 'back', color: back.color }));
        on('gameEnded', (end) => {
            dispatch({ type: 'gameEnded', end, at: performance.now() });
            ended = true;
            source.close();
        });
        source.onerror = () => {
            if (!ended && source.readyState === EventSource.CLOSED) {
                dispatch({ type: 'error', message: seen ? 'The connection to the server was lost. Reload the page to try again.' : NOT_VISIBLE });
            }
        };
        return () => source.close();
    }, [id]);
    return [state, (ply) => dispatch({ type: 'select', ply })];
}
/** A refused request, with the server's reason. */
export class RequestFailed extends Error {
    failure;
    constructor(failure) {
        super(failure.field ? `${failure.field}: ${failure.reason}` : failure.reason);
        this.failure = failure;
    }
}
/** The CSRF token the server keeps in the `XSRF-TOKEN` cookie, sent back as the `X-XSRF-TOKEN` header. */
export function csrfToken(cookies = document.cookie) {
    for (const cookie of cookies.split(';')) {
        const [name, ...value] = cookie.trim().split('=');
        if (name === 'XSRF-TOKEN') {
            return decodeURIComponent(value.join('='));
        }
    }
    return null;
}
/** The headers of a request: JSON when it has a body, the CSRF token when it changes something. */
export function headersOf(method, body, token) {
    const headers = {};
    if (body !== undefined) {
        headers['Content-Type'] = 'application/json';
    }
    if (method !== 'GET' && token) {
        headers['X-XSRF-TOKEN'] = token;
    }
    return headers;
}
export async function call(method, path, body) {
    if (method !== 'GET' && csrfToken() == null) {
        // The server sets the cookie on every answer; a first request makes sure there is one.
        await fetch('/api/site');
    }
    const response = await fetch(path, {
        method,
        headers: headersOf(method, body, csrfToken()),
        body: body === undefined ? undefined : JSON.stringify(body),
    });
    if (!response.ok) {
        let failure = { status: response.status, reason: `The server answered ${response.status}` };
        try {
            failure = { ...failure, ...(await response.json()) };
        }
        catch {
            // No JSON body: keep the status.
        }
        throw new RequestFailed(failure);
    }
    // 202 and 204 come without a body.
    const text = await response.text();
    return (text === '' ? undefined : JSON.parse(text));
}
const VIEWER = crypto.randomUUID();
/**
 * This page's random id. Its streams carry it, so that a game the page follows into waits until the page has it
 * open (ADR 0025). It lasts as long as the page is loaded, which covers the app's own navigation; a duplicated tab
 * gets its own.
 */
export function viewerId() {
    return VIEWER;
}
/** The follow requests in the order they were made, so that a later one is never overtaken by an earlier one. */
let followRequests = Promise.resolve();
const inOrder = (request) => {
    followRequests = followRequests.then(request).catch(() => undefined);
};
/** What this page follows, for the server; `to` is the game it goes to once `from` has ended. Failures are ignored. */
export const followApi = {
    put: (follow) => inOrder(() => call('PUT', `/api/follows/${viewerId()}`, follow)),
    remove: () => inOrder(() => call('DELETE', `/api/follows/${viewerId()}`)),
};
/** One game, running or stored. */
export const fetchGame = (id) => call('GET', `/api/games/${encodeURIComponent(id)}`);
export const tournamentsApi = {
    list: () => call('GET', '/api/tournaments'),
    get: (id) => call('GET', `/api/tournaments/${encodeURIComponent(id)}`),
    create: (settings) => call('POST', '/api/tournaments', settings),
    update: (id, settings) => call('PUT', `/api/tournaments/${encodeURIComponent(id)}`, settings),
    remove: (id) => call('DELETE', `/api/tournaments/${encodeURIComponent(id)}`),
    start: (id) => call('POST', `/api/tournaments/${encodeURIComponent(id)}/start`),
    cancel: (id) => call('POST', `/api/tournaments/${encodeURIComponent(id)}/cancel`),
    /** Fills a slot: a user slot's id, or `open`; in yolo mode the slot may be left out. */
    enter: (id, slot, client, engine) => call('POST', `/api/tournaments/${encodeURIComponent(id)}/entries`, { slot, client, engine }),
    leave: (id, entry) => call('DELETE', `/api/tournaments/${encodeURIComponent(id)}/entries/${entryPath(entry)}`),
    request: (id, client, engine) => call('POST', `/api/tournaments/${encodeURIComponent(id)}/requests`, { client, engine }),
    accept: (id, request) => call('POST', `/api/tournaments/${encodeURIComponent(id)}/requests/${encodeURIComponent(request)}/accept`),
    decline: (id, request) => call('POST', `/api/tournaments/${encodeURIComponent(id)}/requests/${encodeURIComponent(request)}/decline`),
    takeBack: (id, request) => call('DELETE', `/api/tournaments/${encodeURIComponent(id)}/requests/${encodeURIComponent(request)}`),
    declineInvitation: (id) => call('DELETE', `/api/tournaments/${encodeURIComponent(id)}/invitation`),
    clients: () => call('GET', '/api/clients'),
    users: (prefix) => call('GET', `/api/users?prefix=${encodeURIComponent(prefix)}`),
};
/** Opening books (F19). */
export const booksApi = {
    list: () => call('GET', '/api/books'),
    /** Uploads a file as multipart; the browser sets the boundary. */
    upload: async (file, name, variant) => {
        if (csrfToken() == null) {
            await fetch('/api/site');
        }
        const body = new FormData();
        body.append('file', file);
        if (name.trim() !== '') {
            body.append('name', name.trim());
        }
        body.append('variant', variant);
        const token = csrfToken();
        const response = await fetch('/api/books', { method: 'POST', body, headers: token ? { 'X-XSRF-TOKEN': token } : {} });
        if (!response.ok) {
            let failure = { status: response.status, reason: `The server answered ${response.status}` };
            try {
                failure = { ...failure, ...(await response.json()) };
            }
            catch {
                // No JSON body: keep the status.
            }
            throw new RequestFailed(failure);
        }
        return response.json();
    },
    openings: (id, from, limit = 50) => call('GET', `/api/books/${encodeURIComponent(id)}/openings?from=${from}&limit=${limit}`),
    change: (id, change) => call('PATCH', `/api/books/${encodeURIComponent(id)}`, change),
    remove: (id) => call('DELETE', `/api/books/${encodeURIComponent(id)}`),
};
/** An entry's path: `user/client/engine` with each part encoded; entries from before F09 have no engine. */
export function entryPath(entry) {
    return [...entry.client.split('/'), ...(entry.engine ? [entry.engine] : [])].map(encodeURIComponent).join('/');
}
export const accountApi = {
    site: () => call('GET', '/api/site'),
    /** The signed-in user, or null for a guest. */
    me: async () => {
        try {
            return await call('GET', '/api/account');
        }
        catch (error) {
            if (error instanceof RequestFailed && error.failure.status === 401) {
                return null;
            }
            throw error;
        }
    },
    register: (username, email, password, connect) => call('POST', '/api/account/registration', { username, email, password, connect }),
    confirm: (token) => call('POST', '/api/account/confirmation', { token }),
    resend: (email) => call('POST', '/api/account/confirmation/resend', { email }),
    signIn: (login, password, staySignedIn) => call('POST', '/api/session', { login, password, staySignedIn }),
    signOut: () => call('DELETE', '/api/session'),
    signOutEverywhere: () => call('DELETE', '/api/account/sessions'),
    requestReset: (email) => call('POST', '/api/account/password-reset', { email }),
    reset: (token, password) => call('PUT', '/api/account/password-reset', { token, password }),
    setUp: (username, email, password) => call('PUT', '/api/account/setup', { username, email, password }),
    changePassword: (current, password) => call('PUT', '/api/account/password', { current, password }),
    clients: () => call('GET', '/api/account/clients'),
    createClient: (name) => call('POST', '/api/account/clients', { name }),
    newToken: (name) => call('POST', `/api/account/clients/${encodeURIComponent(name)}/token`),
    renameClient: (name, to) => call('PUT', `/api/account/clients/${encodeURIComponent(name)}`, { name: to }),
    deleteClient: (name) => call('DELETE', `/api/account/clients/${encodeURIComponent(name)}`),
    authorization: (code) => call('GET', `/api/client-authorizations/${encodeURIComponent(code)}`),
    approve: (code, name) => call('POST', `/api/client-authorizations/${encodeURIComponent(code)}/approve`, { name }),
    deny: (code) => call('POST', `/api/client-authorizations/${encodeURIComponent(code)}/deny`),
    siteSettings: () => call('GET', '/api/site-settings'),
    saveSiteSettings: (registrationOpen) => call('PUT', '/api/site-settings', { registrationOpen }),
};
/** Something loaded and loaded again every `intervalMs`, or once without one. */
export function usePolled(load, intervalMs, deps = []) {
    const [state, setState] = useState({ data: null, error: null });
    useEffect(() => {
        let active = true;
        const run = () => load()
            .then((data) => active && setState({ data, error: null }))
            .catch((error) => active && setState((previous) => ({ ...previous, error: error.message })));
        run();
        const timer = intervalMs == null ? undefined : window.setInterval(run, intervalMs);
        return () => {
            active = false;
            window.clearInterval(timer);
        };
    }, [intervalMs, ...deps]);
    return state;
}
/** Follows a tournament over SSE: a snapshot, then its changes; `EventSource` reconnects by itself. */
export function useTournamentStream(id) {
    const [state, dispatch] = useReducer(reduceTournament, initialTournamentState);
    useEffect(() => {
        const source = new EventSource(`/api/tournaments/${encodeURIComponent(id)}/events?viewer=${viewerId()}`);
        const on = (type, handle) => source.addEventListener(type, (event) => {
            const message = event;
            handle(JSON.parse(message.data), Number(message.lastEventId));
        });
        let seen = false;
        on('snapshot', (view) => {
            seen = true;
            dispatch({ type: 'snapshot', view });
        });
        on('entry', (entry, version) => dispatch({ type: 'entry', entry, version }));
        on('settings', (settings, version) => dispatch({ type: 'settings', settings, version }));
        on('status', (status, version) => dispatch({ type: 'status', status, version }));
        on('pairing', (games, version) => dispatch({ type: 'pairing', games, version }));
        on('gameStarted', (game, version) => dispatch({ type: 'gameStarted', game, version }));
        on('result', (game, version) => dispatch({ type: 'result', game, version }));
        on('standings', (standings, version) => dispatch({ type: 'standings', standings, version }));
        on('requests', (requests, version) => dispatch({ type: 'requests', requests, version }));
        on('deleted', () => {
            dispatch({ type: 'deleted' });
            source.close();
        });
        source.onerror = () => {
            if (source.readyState === EventSource.CLOSED) {
                dispatch({ type: 'error', message: seen ? 'The connection to the server was lost. Reload the page to try again.' : NOT_VISIBLE });
            }
        };
        return () => source.close();
    }, [id]);
    return state;
}
