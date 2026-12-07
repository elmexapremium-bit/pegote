# Pegote

Creador de stickers para WhatsApp en Android, con estilo pop cómic.

- **Packs estáticos**: desde fotos, con recorte a mano, borrador, varita mágica, quitar fondo liso, textos y borde de pegatina.
- **Packs animados**: desde vídeos, GIF o una imagen con efecto (rebote, latido, temblor, giro, arcoíris…). WebP animado ≤ 500 KB generado en el propio móvil.
- **Stickers con sonido**: prepara un clip 512×512 (vídeo o sticker + audio del vídeo, grabación o archivo) para convertirlo en sticker con sonido desde el editor de WhatsApp.
- **Copias de seguridad**: un .zip que guardas donde quieras (Google Drive, OneDrive, Dropbox o el móvil) y copia automática en una carpeta.
- Añade los packs directamente a WhatsApp y WhatsApp Business.

Sin anuncios, sin cuentas, sin Firebase ni rastreadores.

## Compilación
Cada push a `main` compila con GitHub Actions y, si están los secretos de firma
(`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`), publica el APK
en Releases. La app busca ahí sus actualizaciones.
