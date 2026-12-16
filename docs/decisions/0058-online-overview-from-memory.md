# 0058: The online overview is built in memory; presence is not stored

- **Status:** accepted (F43)
- **Date:** 2026-12-16
- **Decided by:** Peter (2026-12-16, F43's answers)

## Context

Peter (2026-12-16) wants a page that shows which users, clients and engines are connected and in which state:
idle, reserved, or on move. The server already knows all of it, spread over several places: the lobby in `link`
knows the connected clients and their engines, the game events know whose turn it is, the tournament director knows
which entries reserve room on their clients (F22) and which games wait for an away engine (F12). Signed-in web users
leave a session row whose last use is written at most once an hour (F05), too coarse for "online now".

## Decision

- A component in `live` composes the page's state from the lobby, the game events and a new stream of the director's
  reservations and waiting games after each scheduling pass. Web presence comes from a `WebFilter` that keeps the
  last request per signed-in account and the open live streams, in memory.
- Nothing about presence is stored: no table, no column, no migration. After a restart the page starts empty and
  fills as clients reconnect and browsers come back.
- One SSE stream per viewer, the whole state at most once a second, latest wins under backpressure (as ADR 0040);
  each viewer's copy is filtered by what they may see.
- The page is read-only.

## Consequences

- No history of who was online when; adding one later needs its own table and a decision about retention.
- The director gains one more output (its reservations and waiting games per pass); its scheduling is unchanged.
- The lobby carries connected-since, software and protocol version per client.
- Web presence is approximate (5 minutes) and per server instance; BestNode runs one instance.
