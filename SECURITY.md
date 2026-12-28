# Segurança

Para reportar uma vulnerabilidade, abra um *Security Advisory* privado em
**Security → Report a vulnerability** neste repositório. Não publique detalhes em issues públicas.

Notas:
- A chave em `app/keystore/kairo-release.p12` é pública de propósito (assinatura estável para
  instalação e atualização). Não a use para proteger dados. Quem a tiver pode assinar APK com a mesma identidade.
- A memória do utilizador é cifrada com AES-256-GCM numa chave do Android Keystore (não exportável).
