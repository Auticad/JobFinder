#!/bin/sh
# Controllo di fumo del percorso browser -> nginx -> backend con la sessione su cookie.
# Rinnova e chiude la sessione di prova e, nell'account usato, carica e poi elimina un CV di prova (un PDF di 2 MB,
# per provare anche il limite di nginx sul caricamento). Serve il portale avviato (docker compose up -d).
#
#   sh scripts/smoke-test.sh                                  # prova localhost:3000 e 127.0.0.1:3000
#   sh scripts/smoke-test.sh http://localhost:3000            # un solo indirizzo
#   SMOKE_USER=admin SMOKE_PASSWORD=... sh scripts/smoke-test.sh
#   SMOKE_ORIGIN=http://localhost:3000 sh scripts/smoke-test.sh http://localhost:8080   # diretto al backend
#
# Per ogni indirizzo l'intestazione Origin è uguale all'indirizzo (come fa il browser), salvo SMOKE_ORIGIN.

USER_NAME="${SMOKE_USER:-admin}"
if [ -z "${SMOKE_PASSWORD:-}" ]; then
    printf 'Password di %s: ' "$USER_NAME"
    stty -echo 2>/dev/null
    read -r SMOKE_PASSWORD
    stty echo 2>/dev/null
    echo
fi
[ "$#" -eq 0 ] && set -- http://localhost:3000 http://127.0.0.1:3000

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
FAILS=0

check() {   # check "descrizione" esito(0/1) [dettaglio]
    if [ "$2" -eq 0 ]; then echo "  OK    $1"; else echo "  FAIL  $1 ${3:-}"; FAILS=$((FAILS + 1)); fi
}

# escape minimo per inserire la password in un JSON
JSON_PW="$(printf '%s' "$SMOKE_PASSWORD" | sed 's/\\/\\\\/g; s/"/\\"/g')"

for BASE in "$@"; do
    ORIGIN="${SMOKE_ORIGIN:-$BASE}"
    JAR="$TMP/jar"; : > "$JAR"
    echo "== $BASE (Origin: $ORIGIN)"

    CODE="$(curl -s -o "$TMP/body" -D "$TMP/headers" -c "$JAR" -w '%{http_code}' \
        -H "Origin: $ORIGIN" -H 'Content-Type: application/json' \
        -d "{\"username\":\"$USER_NAME\",\"password\":\"$JSON_PW\"}" "$BASE/api/auth/login")"
    check "accesso (200)" "$([ "$CODE" = 200 ] && echo 0 || echo 1)" "-> $CODE"
    [ "$CODE" = 200 ] || { echo "  Interrompo: senza accesso le altre prove non hanno senso"; continue; }

    grep -i '^set-cookie: jf_session' "$TMP/headers" | grep -qi 'httponly'
    check "cookie di sessione HttpOnly" $?
    grep -i '^set-cookie: jf_refresh' "$TMP/headers" | grep -qi 'httponly'
    check "cookie di rinnovo HttpOnly" $?
    grep -i '^set-cookie: xsrf-token' "$TMP/headers" | grep -qi 'httponly'
    check "cookie anti-CSRF leggibile da JavaScript" "$([ $? -eq 0 ] && echo 1 || echo 0)"

    CODE="$(curl -s -o /dev/null -w '%{http_code}' -b "$JAR" -H "Origin: $ORIGIN" "$BASE/api/auth/me")"
    check "lettura con il solo cookie (200)" "$([ "$CODE" = 200 ] && echo 0 || echo 1)" "-> $CODE"

    CSRF="$(awk '$6=="XSRF-TOKEN"{print $7}' "$JAR" | tail -n 1)"
    CODE="$(curl -s -o /dev/null -w '%{http_code}' -b "$JAR" -c "$JAR" -X POST -H "Origin: $ORIGIN" "$BASE/api/auth/refresh")"
    check "rinnovo senza valore CSRF rifiutato (403)" "$([ "$CODE" = 403 ] && echo 0 || echo 1)" "-> $CODE"
    CODE="$(curl -s -o /dev/null -w '%{http_code}' -b "$JAR" -c "$JAR" -X POST -H "Origin: $ORIGIN" -H "X-XSRF-TOKEN: $CSRF" "$BASE/api/auth/refresh")"
    check "rinnovo con valore CSRF (200)" "$([ "$CODE" = 200 ] && echo 0 || echo 1)" "-> $CODE"

    # CV: caricamento (PDF di prova con 2 MB di riempitivo dopo la fine), anteprima del testo, eliminazione
    CSRF="$(awk '$6=="XSRF-TOKEN"{print $7}' "$JAR" | tail -n 1)"
    {
        printf '%%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n'
        printf '3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 612 792]/Contents 4 0 R/Resources<</Font<</F1 5 0 R>>>>>>endobj\n'
        printf '4 0 obj<</Length 120>>stream\nBT /F1 12 Tf 72 720 Td (Curriculum di prova per il controllo di fumo di JobFinder) Tj ET\nendstream\nendobj\n'
        printf '5 0 obj<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>endobj\ntrailer<</Root 1 0 R/Size 6>>\n%%%%EOF\n'
        head -c 2097152 /dev/zero | tr '\0' ' '
    } > "$TMP/prova.pdf"
    # Percorso relativo dopo cd: con Git Bash su Windows il percorso /tmp dentro "-F file=@..." non viene tradotto per curl.exe
    CODE="$(cd "$TMP" && curl -sS -o cv.json -w '%{http_code}' -b "$JAR" -c "$JAR" -H "Origin: $ORIGIN" -H "X-XSRF-TOKEN: $CSRF" \
        -F "file=@prova.pdf;filename=prova-smoke.pdf" "$BASE/api/candidate/cv" 2>"$TMP/curl.err")"
    check "caricamento di un CV da 2 MB (201)" "$([ "$CODE" = 201 ] && echo 0 || echo 1)" "-> $CODE $(head -c 200 "$TMP/cv.json" 2>/dev/null) $(head -c 200 "$TMP/curl.err" 2>/dev/null)"
    if [ "$CODE" = 201 ]; then
        CV_ID="$(sed 's/.*"cv":{"id":\([0-9][0-9]*\).*/\1/' "$TMP/cv.json")"
        TXT="$(curl -s -b "$JAR" -H "Origin: $ORIGIN" "$BASE/api/candidate/cv/$CV_ID/text")"
        echo "$TXT" | grep -q 'Curriculum di prova'
        check "testo del CV estratto" $?
        CODE="$(curl -s -o /dev/null -w '%{http_code}' -b "$JAR" -c "$JAR" -X DELETE -H "Origin: $ORIGIN" -H "X-XSRF-TOKEN: $CSRF" "$BASE/api/candidate/cv/$CV_ID")"
        check "CV di prova eliminato (204)" "$([ "$CODE" = 204 ] && echo 0 || echo 1)" "-> $CODE"
    fi

    CODE="$(curl -s -o /dev/null -w '%{http_code}' -b "$JAR" -c "$JAR" -X POST -H "Origin: $ORIGIN" "$BASE/api/auth/logout")"
    check "uscita (204)" "$([ "$CODE" = 204 ] && echo 0 || echo 1)" "-> $CODE"
done

echo
if [ "$FAILS" -eq 0 ]; then echo "TUTTO OK"; else echo "$FAILS controlli falliti"; exit 1; fi
