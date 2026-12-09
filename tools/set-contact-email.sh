#!/usr/bin/env bash
# Fills in the public contact e-mail everywhere it is used: the app (gradle.properties),
# the privacy policy (docs/) and the Play Store notes (play-store/).
# Usage: ./tools/set-contact-email.sh you@example.com   (run from the repository root)
set -euo pipefail
email="${1:-}"
if [[ ! "$email" =~ ^[^@[:space:]]+@[^@[:space:]]+\.[^@[:space:]]+$ ]]; then
  echo "Gebruik: $0 jouwadres@gmail.com" >&2
  exit 1
fi
cd "$(dirname "$0")/.."
sed -i.bak "s/^spraakie.contactEmail=.*/spraakie.contactEmail=$email/" gradle.properties && rm gradle.properties.bak
for f in docs/privacy/index.html play-store/README.md; do
  sed -i.bak "s/CONTACT_EMAIL/$email/g" "$f" && rm "$f.bak"
done
grep -n "contactEmail" gradle.properties
grep -c "$email" docs/privacy/index.html play-store/README.md
echo "Klaar. Bouw de app opnieuw zodat het adres ook in de app staat."
