# Jarvis para Android (app nativa, Kotlin)

Qué hace:
- Lee el calendario del celular (incluye Google Calendar si lo tienes sincronizado).
- Te avisa antes de cada evento. Los avisos se reflejan en tu reloj porque son notificaciones normales del celular.
- Manda avisos y mensajes a tu Discord con un webhook.
- Habla y entiende voz en español.
- Se activa solo al prender el celular.
- Todo se configura dentro de la app, en Ajustes.

## Novedades de la versión 2
- Di «Jarvis» y aparece un panel sobre cualquier app (hay que dar el permiso "Mostrar sobre otras apps").
- Busca en Google, responde "qué es / quién es" con Wikipedia, clima, noticias, imágenes.
- Abre apps, pone alarmas y temporizadores, llama, manda WhatsApp, rutas en el mapa, YouTube y Spotify.
- Linterna, volumen, batería, calculadora, chistes, agenda y Discord.

## Instalar con un click (sin Android Studio)

1. Entra a github.com, crea una cuenta gratis y un repositorio nuevo (por ejemplo "jarvis").
2. Sube todo el contenido de esta carpeta al repositorio. Incluye la carpeta oculta `.github`.
   En la web: "Add file" -> "Upload files" y arrastra todo. Si no ves `.github`, súbela desde un computador.
3. Espera unos 5 minutos. Mira la pestaña "Actions": cuando salga un check verde, ya está compilado.
4. Desde el celular abre: github.com/TU_USUARIO/jarvis/releases/latest y toca **Jarvis.apk**.
5. Abre el archivo descargado y toca "Instalar". La primera vez Android pide permitir instalar apps desde el navegador.
6. Abre Jarvis, acepta los permisos y configura tu nombre y tu webhook de Discord en Ajustes.

Cada vez que cambies algo y lo subas, GitHub vuelve a compilar y actualiza el mismo enlace.

## Con Android Studio (opcional)
File -> Open -> carpeta Jarvis -> Build -> Build APK(s). Queda en `app/build/outputs/apk/debug/app-debug.apk`.

## Play Store
Este APK es de instalación directa. Para la Play Store hace falta firmarlo con tu propia llave, generar un `.aab` y una cuenta de Play Console (USD 25, pago único).
