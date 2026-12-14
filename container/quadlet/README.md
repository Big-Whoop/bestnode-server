# The server as systemd services with Podman (Quadlet)

Rootless, started by systemd, updated by `podman auto-update` (F31). Needs Podman 4.6 or newer.

```sh
mkdir -p ~/.config/containers/systemd
cp bestnode*.container bestnode*.volume bestnode*.network ~/.config/containers/systemd/
openssl rand -hex 32 | podman secret create bestnode-database-password -
# set BESTNODE_SITE_URL (and SMTP) in ~/.config/containers/systemd/bestnode-server.container
systemctl --user daemon-reload
systemctl --user start bestnode-server
journalctl --user -u bestnode-server | grep -A 3 "initial"     # the admin's initial password (F13)
loginctl enable-linger "$USER"                                  # keep running without a login
systemctl --user enable --now podman-auto-update.timer          # pull new images of the tag daily
```

The site is at `http://localhost:8080`; put a reverse proxy in front for HTTPS (the server README says what it
must pass). The database is reachable only from the server's container. The units start at boot through
`WantedBy=default.target`. The server starts after the database's unit, not after it is healthy: on a first start
it may fail once while PostgreSQL creates its files and is started again by `Restart=always`.

Backup: `podman exec bestnode-db pg_dump -U bestnode bestnode > backup.sql`.
