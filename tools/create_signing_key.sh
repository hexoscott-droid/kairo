#!/usr/bin/env bash
# Cria a chave de assinatura ESTAVEL do KAIRO e grava-a como segredos do GitHub.
#
# Executar UMA VEZ, no seu computador (nao no CI), com:
#   - gh autenticado (gh auth login) e permissao de administracao do repositorio
#   - JDK instalado (keytool e openssl)
#
#   bash tools/create_signing_key.sh hexoscott-droid/kairo
#
# A chave fica em ~/kairo-signing (FORA do repositorio). Faca uma copia de seguranca dessa pasta:
# se a chave for perdida, nao e possivel atualizar a app instalada sem desinstalar.
set -euo pipefail

REPO="${1:-hexoscott-droid/kairo}"
OUT="${HOME}/kairo-signing"
JKS="${OUT}/kairo-release.jks"
PASS_FILE="${OUT}/passwords.txt"

if [ -e "$JKS" ]; then
  echo "Ja existe $JKS. Nao sobrescrevo a chave. Use a existente." >&2
  exit 1
fi

for cmd in keytool openssl gh; do
  command -v "$cmd" >/dev/null || { echo "Falta '$cmd'." >&2; exit 1; }
done

mkdir -p "$OUT"
chmod 700 "$OUT"

PASS="$(openssl rand -hex 16)"   # 32 caracteres hexadecimais, sem pipes (seguro com pipefail)

keytool -genkeypair -keystore "$JKS" -storetype PKCS12 \
  -alias kairo -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass "$PASS" -keypass "$PASS" \
  -dname "CN=KAIRO, O=KAIRO, C=MZ" >/dev/null

{
  echo "KAIRO_KEYSTORE_PASSWORD=$PASS"
  echo "KAIRO_KEY_ALIAS=kairo"
  echo "KAIRO_KEY_PASSWORD=$PASS"
} > "$PASS_FILE"
chmod 600 "$PASS_FILE"

# Segredos: o conteudo nunca aparece no terminal nem no repositorio.
base64 < "$JKS" | tr -d '\n' | gh secret set KAIRO_KEYSTORE_B64 -R "$REPO"
gh secret set KAIRO_KEYSTORE_PASSWORD -R "$REPO" --body "$PASS"
gh secret set KAIRO_KEY_ALIAS -R "$REPO" --body "kairo"
gh secret set KAIRO_KEY_PASSWORD -R "$REPO" --body "$PASS"

echo "Chave criada em $OUT e segredos gravados em $REPO."
echo "Faca uma copia de seguranca desta pasta agora."
