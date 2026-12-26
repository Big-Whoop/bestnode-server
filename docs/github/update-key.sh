#!/usr/bin/env bash
# BestNode's update key (ADR 0041, 0069). Peter runs it, logged in to gh as himself: agents' tokens may not change
# environments or secrets, and no agent ever sees a private key. Needs gh and openssl.
#
#   update-key.sh new <file.pem>       makes a key pair: the private half goes to the file (keep it in the password
#                                      manager, then delete the file), the public half is printed for the code
#   update-key.sh protect <file.pem>   makes the key the one that signs releases, usable only by the release workflow
#                                      on main: in the environment "release" of both repositories, and removes the
#                                      repository secret, which a workflow on any branch could read
set -euo pipefail
command=${1:-} file=${2:-}
[ -n "$file" ] && { [ "$command" = new ] || [ "$command" = protect ]; } \
  || { sed -n '5,11s/^# \{0,1\}//p' "$0"; exit 2; }
root=$(cd "$(dirname "$0")/../.." && pwd)
public() { openssl pkey -in "$1" -pubout -outform DER | base64 | tr -d '\n'; }

if [ "$command" = new ]; then
  [ ! -e "$file" ] || { echo "$file exists already"; exit 1; }
  (umask 077 && openssl genpkey -algorithm ed25519 -out "$file")
  echo "private half: $file (into the password manager, then delete the file; never into a chat)"
  echo "public half, for the code: $(public "$file")"
  exit 0
fi

# only a key that installed servers and clients trust may sign, else they never update again
key=$(public "$file")
[ "${#key}" = 60 ] || { echo "$file is not a private Ed25519 key"; exit 1; }
grep -qF "$key" "$root/server/src/main/java/ch/fahsel/bestnode/server/update/ReleaseProperties.java" \
  || { echo "this key is not compiled into the server: release its public half first (see docs/security-check.md)"; exit 1; }
for repo in Big-Whoop/bestnode-server Big-Whoop/bestnode-client; do
  echo "== $repo"
  gh api -X PUT "repos/$repo/environments/release" --silent --input - <<'JSON'
{"deployment_branch_policy": {"protected_branches": false, "custom_branch_policies": true}}
JSON
  policies="repos/$repo/environments/release/deployment-branch-policies"
  gh api "$policies" --jq '.branch_policies[] | select(.name != "main" or (.type // "branch") != "branch") | .id' \
    | while read -r id; do gh api -X DELETE "$policies/$id" --silent; done
  if [ -z "$(gh api "$policies" --jq '.branch_policies[] | select(.name == "main") | .id')" ]; then
    gh api -X POST "$policies" -f name=main -f type=branch --silent
  fi
  gh secret set BESTNODE_UPDATE_KEY --repo "$repo" --env release < "$file"
  if gh secret list --repo "$repo" --json name --jq '.[].name' | grep -qx BESTNODE_UPDATE_KEY; then
    gh secret delete BESTNODE_UPDATE_KEY --repo "$repo"
  fi
  # what is live now, so that it is seen and not assumed
  [ "$(gh api "$policies" --jq '[.branch_policies[].name] | join(",")')" = main ] || { echo "the environment is not limited to main"; exit 1; }
  gh secret list --repo "$repo" --env release --json name --jq '.[].name' | grep -qx BESTNODE_UPDATE_KEY
  echo "only main reaches the update key"
done
