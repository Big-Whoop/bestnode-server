#!/usr/bin/env bash
# Sets up the GitHub protection of both repositories (ADR 0045). Peter runs it once, logged in to gh as himself:
# agents' tokens may not change rulesets or settings. Run it only once a repository is public: secret scanning
# needs that, and rulesets are not enforced on a private repository of a free account. Running it again brings the
# rulesets back to the JSON files here. Needs gh and jq.
set -euo pipefail
command -v jq > /dev/null || { echo "this script needs jq"; exit 1; }
cd "$(dirname "$0")"
owner=Big-Whoop

for repo in bestnode-server bestnode-client; do
  r="repos/$owner/$repo"
  echo "== $repo"
  [ "$(gh api "$r" --jq .visibility)" = public ] || { echo "$repo is not public yet: skipped"; continue; }

  # rulesets: main through pull requests with a green build, squash only; release tags never moved or deleted
  for file in ruleset-main.json ruleset-release-tags.json; do
    name=$(jq -r .name "$file")
    id=$(gh api "$r/rulesets?includes_parents=false&per_page=100" --jq ".[] | select(.name == \"$name\") | .id")
    if [ -n "$id" ]; then
      gh api -X PUT "$r/rulesets/$id" --input "$file" --jq '"ruleset \(.name) updated (\(.id))"'
    else
      gh api -X POST "$r/rulesets" --input "$file" --jq '"ruleset \(.name) created (\(.id))"'
    fi
  done

  # squash only, as the ruleset asks
  gh api -X PATCH "$r" -F allow_squash_merge=true -F allow_merge_commit=false -F allow_rebase_merge=false --silent

  # secret scanning with push protection, Dependabot alerts, private vulnerability reports
  gh api -X PATCH "$r" --silent --input - <<'JSON'
{"security_and_analysis": {"secret_scanning": {"status": "enabled"}, "secret_scanning_push_protection": {"status": "enabled"}}}
JSON
  gh api -X PUT "$r/vulnerability-alerts" --silent
  gh api -X PUT "$r/private-vulnerability-reporting" --silent

  # Actions: every workflow of an outside contributor waits for approval, the token reads only unless a workflow
  # asks for more, no workflow approves pull requests, and only GitHub's own actions run
  gh api -X PUT "$r/actions/permissions/fork-pr-contributor-approval" -f approval_policy=all_external_contributors --silent
  gh api -X PUT "$r/actions/permissions/workflow" -f default_workflow_permissions=read -F can_approve_pull_request_reviews=false --silent
  gh api -X PUT "$r/actions/permissions" -F enabled=true -f allowed_actions=selected --silent
  gh api -X PUT "$r/actions/permissions/selected-actions" -F github_owned_allowed=true -F verified_allowed=false --silent
  echo "done"
done
