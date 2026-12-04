#!/bin/bash
cd /tmp/mb
T=$(cat /tmp/.ghtok)
git add -A >/dev/null; git commit -qm "$1" 2>/dev/null
git push -q -f "https://x-access-token:${T}@github.com/techegyptian/matbakhy-updates.git" HEAD:refs/heads/v1.1-library 2>&1 | sed "s/${T}/[tok]/g" | tail -3
echo pushed
