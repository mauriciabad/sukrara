---
title: Política de privacidad
description: Qué guarda Sukrara en tu móvil, qué envía y adónde (solo cuando activas una función) y cómo borrarlo. Sin cuenta, sin servidor, sin analíticas.
---

*Sukrara para Android (la versión de Google Play y la de GitHub), Sukrara para Mac (la versión de la App Store y la de
GitHub), Sukrara para Windows, Sukrara para Garmin (la esfera Sukrara Aura, la app de reloj Sukrara y Sukrara campo de datos, de la tienda
Connect IQ o de GitHub), Sukrara para Pebble (las esferas Sukrara Hills y Sukrara Tilt, la app de reloj y el plugin, de la
tienda de Pebble o de GitHub), Sukrara para iPhone (prueba privada en TestFlight) y esta web. Última modificación: 2026-12-27; cada cambio está en [el historial del proyecto](https://github.com/mauriciabad/sukrara/commits/main/website/src/content/docs/es/privacy.md).*

**En resumen:** Sukrara no tiene cuentas, ni servidor propio, ni analíticas, ni anuncios, ni informes de fallos. Tu
glucosa, tus tratamientos y tus ajustes se quedan en tu móvil. Algo sale del móvil solo cuando activas una función que
lo envía, y solo adonde indica esa función: las personas con las que compartes (con cifrado de extremo a extremo, así
que nadie por el camino puede leerlo) o un servicio en el que inicias sesión tú (LibreView, Tidepool, CareLink, Dexcom Share,
tu sitio de Nightscout) o, si lo eliges para [el micrófono](#microphone), el servicio de voz de tu móvil. El desarrollador no recibe nada de ello, solo
[un informe o una idea que envíes](#reports).

Sukrara lo desarrolla Maurici Abad (España) como software libre
([código fuente](https://github.com/mauriciabad/sukrara), GPL-3.0-or-later). Preguntas o solicitudes:
**support-googleplay@a.mauri.app**, o [una incidencia en GitHub](https://github.com/mauriciabad/sukrara/issues).

## Qué se queda en tu móvil

- **Lecturas de glucosa** de tu sensor (o de la persona a la que sigues): se guardan sin límite de tiempo, hasta que
  desinstales Sukrara.
- **Tratamientos** que añades (unidades de insulina rápida o lenta, hidratos en gramos, una nota corta) y dosis leídas
  de una pluma de insulina (con el número de serie de la pluma): se guardan hasta que los borres o desinstales Sukrara.
- <span id="microphone"></span>**Lo que le dices al micrófono** del formulario de tratamientos (Android). Está desactivado hasta que lo actives ahí. Solo escucha cuando lo
  tocas, y se para solo. Sukrara no guarda ni el sonido ni lo que has dicho, solo el tratamiento que guardas. Si el formulario se
  cierra antes de que guardes, por ejemplo con el móvil bloqueado, sus cantidades esperan en el móvil hasta 12 horas. Con *En este móvil*, Android convierte tu
  voz en palabras en el propio móvil, sin internet. La otra opción, el servicio de voz de tu móvil, está en la tabla de abajo.
- **Tus ajustes**, tu nombre de perfil y la imagen generada (que solo ven las personas con las que compartes), y el
  emparejamiento del sensor.
- **Claves e inicios de sesión**: las claves para compartir, los tokens de LibreView, Tidepool, Nightscout y CareLink
  cuando los usas, y tu correo y contraseña de LibreView en cuanto inicias sesión en LibreView (así inicias sesión una sola vez
  para iniciar sensores y para la subida a LibreView; *Cerrar sesión* los borra), y tu cuenta de Dexcom mientras tengas la sesión iniciada en Dexcom Share. Se cifran con una clave del Android
  Keystore del móvil. El correo de una cuenta de LibreView o Tidepool se guarda en el almacenamiento propio de Sukrara
  para que los ajustes puedan mostrar qué cuenta tiene la sesión iniciada.
- **La notificación de MiniMed Mobile**, cuando MiniMed es tu fuente: Sukrara lee la notificación de estado de MiniMed
  Mobile en el móvil (la glucosa, su flecha, la insulina activa y la línea de estado de la bomba) y guarda las lecturas
  como cualquier otra. También lee las alertas de la bomba que muestra MiniMed Mobile; una que no
  conoce va al registro de diagnóstico con sus cifras ocultas, que solo sale del móvil si lo compartes. Cualquier otra
  notificación que Android le pase, de MiniMed Mobile o de otra app, se descarta y nunca se registra.
- **Las notificaciones de Omnipod 5**, si eliges *Omnipod 5* en Ajustes › Fuente › *Elegir bomba*: Sukrara lee en el móvil las
  notificaciones de la app de Omnipod 5 (el modo, la insulina activa y las alarmas de la bomba) y las guarda con los datos
  de tu bomba. Una que no puede leer va al registro de diagnóstico con sus cifras ocultas. Mientras se ve la glucosa de
  otra persona, no se guarda ni se comparte nada de ello.
- **Lo que suena en tu móvil**, con *Glucosa en la portada de la música* activado (Ajustes › Android Auto) y solo con Android Auto conectado: Sukrara ve
  qué app de música suena, el título, el artista, el álbum, la portada, la posición y sus botones. Los muestra de nuevo con tu glucosa y le
  pasa a esa app los botones que tocas. Android solo deja ver esto a una app con acceso a las notificaciones; para la música,
  Sukrara no lee ninguna notificación. Lo que suena nunca se guarda ni se escribe en el registro de diagnóstico. Sukrara solo guarda que un
  coche se conectó alguna vez, y el registro de diagnóstico dice cuándo se conectó y se fue Android Auto.
- **Los datos de tu bomba de insulina**, de cualquier fuente que conectes: la insulina activa, los bolos, las dosis
  automáticas, los modos, las alarmas y lo que le queda, guardados como tus tratamientos. Llegan a quienes te siguen al
  compartir (más abajo).
- **El historial que importas** (Compartir con apps › Importar historial): un archivo de LibreView o de CareLink que
  eliges se lee en el móvil (una copia espera en la caché de Sukrara hasta que acaba su importación) y no se guarda,
  solo sus lecturas y entradas; la cabecera de un archivo de CareLink (tu
  nombre, fecha de nacimiento y números de serie) no se lee. Descargar tus últimos 90 días de CareLink pide al servicio
  de informes de CareLink con el inicio de sesión de CareLink que ya tienes (tu id de paciente, los días pedidos, la
  hora de tu móvil) y lee la exportación que hace de la misma forma; solo se guarda hasta dónde llegó la importación
  (los días hechos, los recuentos) hasta que termina.
- **Un registro de diagnóstico** de lo que ha hecho Sukrara (llegó una lectura, sonó una alerta), nunca qué decía una
  lectura. No sale del móvil salvo que lo envíes en un informe.
- **Un informe que estás escribiendo** y las imágenes que le has añadido, ya tapadas, hasta que lo envíes y toques *Listo*
  o lo elimines.
- **Qué detuvo Sukrara** las últimas veces, si alguna vez se cerró por un error: en qué parte del código, la hora, la versión
  de la app, el modelo del móvil y su espacio libre. Nunca un valor de glucosa ni un nombre. No sale del móvil salvo que lo
  envíes en un informe.

Solo Sukrara puede leer su almacenamiento. La copia de seguridad de Android y la transferencia entre dispositivos están
desactivadas para Sukrara, así que nada de ello va a una copia de seguridad de Google. Desinstalar Sukrara, o *Borrar
almacenamiento* en los ajustes de Android para Sukrara, lo borra todo.

## Qué sale de tu móvil, y solo cuando lo activas

| Función (dónde la activas) | Qué se envía | Destino |
|---|---|---|
| **Compartir con personas por internet** (paso *Tus seguidores* de la configuración o Ajustes › Compartir; ahí se puede desactivar *Por internet*) | Lecturas, alertas, tratamientos y notas, el estado de tu bomba de insulina, los ajustes que replican los seguidores, tu nombre y tu imagen: todo con cifrado de extremo a extremo (NIP-44) para las personas a las que has dado acceso. Una copia de seguridad de tu configuración de compartir (tus seguidores con sus nombres e imágenes, tus invitaciones abiertas, las claves) va cifrada de extremo a extremo con tu propia clave, así que solo tu móvil (o aquel en el que la restaures) puede leerla. Tu móvil los publica desde el momento en que se configura la función de compartir, para que un seguidor pueda ponerse al día. | Relays Nostr públicos (por defecto nos.lol, relay.primal.net, nostr.mom, relay.snort.social), por conexiones cifradas. Los relays no pueden leer el contenido. Sí ven tu dirección IP, la versión de Sukrara, claves públicas aleatorias (una de ellas no cambia mientras compartas), la hora, el tamaño y el tipo de cada mensaje (una lectura en directo, una alerta, datos guardados, un mensaje de clave o de invitación) y cuándo caduca, y cuándo alguien sigue el mismo flujo. |
| **Compartir por Bluetooth** (Ajustes › Compartir › *Por Bluetooth cerca*, activado en cuanto tienes un seguidor; *Emparejar cerca*) | Los mismos mensajes cifrados que reciben los relays, de móvil a móvil: cualquier dispositivo al alcance del Bluetooth que los pida los recibe, y solo tus seguidores pueden leerlos. Mientras *Emparejar cerca* está abierto (hasta 10 minutos), los dispositivos al alcance también pueden leer tu nombre, tu imagen, un código de invitación de un solo uso y tus relays; los dos confirmáis un código de 6 cifras antes de que se comparta nada. | Dispositivos cercanos (los móviles y Macs de tus seguidores lo leen) |
| **Enlace o código QR de invitación** (Ajustes › Compartir) | Un enlace de un solo uso, válido 24 horas. Su secreto va después del `#`, que los navegadores nunca envían a esta web. Quien tenga el enlace puede ver tu nombre, tu imagen y tus relays y pedir seguirte; tú decides con *Permitir*. | A quien se lo des |
| **Inicio de sesión en LibreView** (la configuración, un sensor nuevo, Ajustes › Sensor o Compartir con apps › LibreView: una sola cuenta para la app) | Tu correo y contraseña de LibreView, para obtener el ID de receptor de tu cuenta (para iniciar sensores Libre 3). Se guardan cifrados en el móvil hasta que cierres sesión, así que inicias sesión una sola vez. | Abbott (api.libreview.io) |
| **Subida a LibreView** (Compartir con apps › LibreView) | Tu correo y contraseña de LibreView cuando inicia sesión (con la cuenta anterior); después, lecturas de glucosa con su hora (y, por tanto, tu zona horaria) y tendencia, insulina, hidratos y notas, inicios de sensor, un ID de dispositivo aleatorio para esta instalación, el número del sensor actual (que se marca como sensor activo de la cuenta), y el nombre y la fecha de nacimiento que ya tiene tu cuenta de LibreView. | Abbott (LibreView; sus ajustes, de fsll3.freestyleserver.com) |
| **Subida a Tidepool** (Compartir con apps › Tidepool) | Tu correo y contraseña de Tidepool al iniciar sesión; después, lecturas de glucosa con su hora y tendencia, insulina, hidratos, notas, tu zona horaria, el modelo del sensor, la versión de Sukrara y un nombre de dispositivo aleatorio. Un seguidor puede activarla para la persona a la que sigue: entonces las lecturas de esa persona van a la cuenta de Tidepool con la que inicia sesión el seguidor. *Importar historial* desde Tidepool inicia sesión del mismo modo y solo descarga. | Tidepool (api.tidepool.org) |
| **LibreLinkUp como fuente** (configuración inicial o Ajustes › Fuente, móvil o Mac) | El correo y la contraseña de LibreLinkUp con los que inicias sesión (guardados cifrados en el dispositivo, el llavero del Mac, con el token que da LibreLinkUp, hasta que cierres sesión; nunca en una copia ni una exportación); Sukrara lee la glucosa, su tendencia y el número y el inicio del sensor de la persona a la que sigue la cuenta. No envía nada más: mientras LibreLinkUp es tu fuente, la subida a LibreView no envía nada. Para decir cuándo acaba el mantenimiento de LibreView y avisar antes de uno previsto, Sukrara también lee la página de estado pública de Abbott (cada 6 horas, cada 10 minutos durante el mantenimiento, solo mientras LibreLinkUp es tu fuente): no se envía nada tuyo; el proveedor de la página de estado de Abbott ve tu dirección IP. | Abbott (api.libreview.io y sus servidores regionales, api-&lt;región&gt;.libreview.io; la página de estado, status.freestyle.abbott) |
| **Dexcom Share como fuente** (configuración inicial o Ajustes › Fuente, móvil o Mac) | El usuario, correo o teléfono y la contraseña de la cuenta de Dexcom con la que inicias sesión, y el país que eliges, que solo decide el servidor. Se guardan cifrados en el dispositivo (el Android Keystore, el Llavero del Mac) con los identificadores de la cuenta y de la sesión, hasta que cierres sesión (el nombre de una cuenta que Dexcom bloqueó, hasta que acabe el bloqueo); nunca en una copia ni una exportación. Sukrara solo los envía a Dexcom, directamente desde tu dispositivo, con su propio nombre y versión y el identificador de aplicación de Dexcom, que Share exige. Lee la glucosa, su tendencia y su hora, cada 5 minutos más o menos, y no sube nada a Dexcom. Las condiciones de Dexcom no permiten que otras apps inicien sesión: es tu cuenta, así que decides tú. | Dexcom (share2.dexcom.com en Estados Unidos, share.dexcom.jp en Japón, shareous1.dexcom.com en los demás países) |
| **MiniMed CareLink** (Ajustes › Fuente, en el móvil o el Mac: *Añadir CareLink* junto a la notificación de MiniMed Mobile, o CareLink solo) | Inicias sesión en la propia página de Medtronic (la pestaña de inicio de sesión de Chrome, o una vista web que se borra después donde Chrome no puede; la hoja de inicio de sesión del Mac): Sukrara nunca ve tu contraseña. Solo guarda lo que devuelve CareLink, los tokens con el usuario, el rol y la región de la cuenta (y, con una cuenta de cuidador, la persona elegida), cifrados con el Android Keystore o en el Llavero del Mac, nunca en una copia ni una exportación; *Cerrar sesión en CareLink* revoca la sesión en CareLink y los borra. Cada 5 minutos, y una o dos veces más cuando MiniMed Mobile muestra un cambio, pide a CareLink las últimas 24 horas de glucosa y tendencia de esa persona, el tiempo que le queda al sensor, los bolos y comidas puestos a mano en la bomba y el estado de la bomba (insulina activa, dosis automáticas, modos, reservorio, baterías); una cuenta de cuidador también lista a las personas que sigue. Cada petición lleva el usuario, la persona elegida y la versión de la app; Sukrara no sube nada a CareLink. | Medtronic (CareLink: clcloud.minimed.eu, carelink.minimed.eu y el inicio de sesión en carelink-login.minimed.eu; .com en Estados Unidos) |
| **Medtrum EasyView** (tu bomba de insulina, en el móvil o el Mac) | El correo y la contraseña de la cuenta de seguidor de EasyView con la que inicias sesión, guardados cifrados en el dispositivo (el Llavero del Mac) y nunca en una copia ni una exportación. Sukrara lee los nombres de las personas a las que sigue la cuenta para preguntarte de quién es la bomba; si es de la persona cuya glucosa ves, lee esa bomba cada 2 minutos, y hasta entonces no pide nada más. No sube nada. | Medtrum (easyview.medtrum.eu, o easyview.medtrum.fr en Francia) |
| **Tandem Source** (Importar historial) | Inicias sesión en la propia página de Tandem: Sukrara nunca ve tu contraseña ni guarda la sesión. Descarga una vez el registro de tu bomba y no sube nada. | Tandem (tandemdiabetes.com) |
| **Nightscout como fuente** (configuración inicial o Ajustes › Fuente, en el móvil o el Mac) | Tu token de acceso (que se cambia por un inicio de sesión de corta duración) o tu API secret (enviado solo como su hash SHA-1), guardado cifrado en el dispositivo; Sukrara lee la glucosa y los tratamientos del sitio y, con *Tratamientos en ambos sentidos*, escribe la insulina, los hidratos y las notas que registras aquí con un nombre de dispositivo aleatorio. Solo a una dirección `https://`. Nada de lo que vino del sitio se vuelve a subir a él. | Tu propio sitio de Nightscout (o el de la persona) |
| **Subida a Nightscout** (Compartir con apps › Nightscout) | Lecturas de glucosa, insulina, hidratos, notas, cambios de sensor (con el número del sensor), el nivel de batería del móvil y si se está cargando, y un nombre de dispositivo aleatorio. Solo a una dirección `https://`. | Tu propio sitio de Nightscout |
| **El servicio de voz de tu móvil** (el micrófono del formulario de tratamientos, si ahí eliges el servicio en vez de *En este móvil*) | El sonido de tu voz, desde que tocas hasta que deja de escuchar, y el idioma. El servicio lo convierte en palabras y se las da a Sukrara; Sukrara no envía nada más. Es el que tu móvil usa para todas las apps, y el formulario dice su nombre antes de que lo uses. Hoy el móvil no entiende el catalán por sí solo, únicamente el servicio de Google. Un servicio sin acceso a internet deja el sonido en el móvil, y el formulario lo dice. | La empresa de ese servicio, con su propia política de privacidad: a menudo Google ([su política](https://policies.google.com/privacy?hl=es)) |
| **Health Connect** (Compartir con apps › Health Connect) | Tus lecturas de glucosa (solo escritura; Sukrara no lee nada de Health Connect). Si lo desactivas, se quedan en Health Connect; bórralas allí. | Health Connect, en tu móvil |
| **Sukrara en tu reloj Garmin** (Compartir con apps › Garmin, activado siempre que Garmin Connect está instalado) | A cada app de Sukrara en tu reloj (las esferas, la app del reloj, el campo de datos), solo lo que muestra: cada lectura y las horas recientes (hasta 24), el estado de tus alertas y la que suena ahora, tus tratamientos (hasta 24 horas) y cantidades habituales, el tiempo en rango y los números del informe de glucosa, las fechas del sensor y los ajustes de visualización; a la app del reloj, además, una clave que firma lo que devuelve. Cada app pide también lo mismo a este móvil (127.0.0.1:17582), que solo se abre mientras se sabe que un reloj tiene una app de Sukrara: entonces cualquier app de este móvil también puede leerlo, y otras esferas de tu reloj pueden leer la parte de las esferas del mismo modo (solo lectura). De vuelta desde la app del reloj, a través de Garmin Connect en este móvil a Sukrara en él (127.0.0.1): los tratamientos que registras y los silencios que pones ahí, cada uno firmado, para que ninguna otra app pueda añadirlos. El campo de datos guarda tu glucosa en la actividad (activado por defecto, un ajuste del campo lo desactiva); tu reloj la sincroniza con tu cuenta de Garmin junto con el resto de la actividad. El interruptor *Enviar a Sukrara en tu reloj* lo desactiva todo. | Tu reloj Garmin, a través de Garmin Connect en este móvil; la glucosa de una actividad, con la actividad, a tu cuenta de Garmin |
| **Sukrara en tu Pebble** (Compartir con apps › Pebble, desactivado hasta que lo activas) | A la esfera o la app de Sukrara mientras está abierta en el reloj, solo lo que muestra: cada lectura y las horas recientes (hasta 24), el estado de tus alertas y la que suena ahora, tus tratamientos (hasta 24 horas) y cantidades habituales, el tiempo en rango y los números del informe de glucosa, las fechas del sensor y qué hace tu bomba; a la app de reloj, también una clave que firma lo que devuelve. Va a través de la app con la que está emparejado el reloj en este móvil, la app Pebble o Gravel, y solo a una cuya firma conoce Sukrara. De vuelta de la app de reloj: los tratamientos que registras y los silencios que pones ahí. Una alerta que llega como notificación la lee esa app como cualquier otra notificación. **El plugin de Sukrara**, solo cuando lo conectas y dices que sí en Sukrara: tu glucosa, sus horas recientes y tu rango, al plugin dentro de la app Pebble, desde este mismo móvil (127.0.0.1:17583), que solo responde a la clave que permitiste. El plugin los da a esferas de otros: la app Pebble te pregunta antes de que los reciba una esfera que puede enviar datos fuera del móvil; una que no puede quizá los muestre sin preguntar. | Tu Pebble, a través de la app Pebble o Gravel en este móvil; con el plugin, las esferas de otros que uses |
| **Sukrara en Android Auto** | Al abrir Sukrara en el coche, los ocupantes pueden ver el valor, la tendencia, la hora, la gráfica y las métricas de tu glucosa o de la persona a la que sigues. Puedes desactivarlo en Ajustes › Android Auto. No se envía por internet. | Android Auto en este móvil y la pantalla central del coche |
| **Android Auto** (Ajustes › Android Auto › *Glucosa en la portada de la música*) | Una imagen con tu glucosa (o la de la persona a la que sigues), su flecha, las últimas horas y las métricas que elijas, en la portada de lo que suena. Sukrara se la da a Android Auto en este móvil, que la muestra en la pantalla del coche: la ven todos los que van en él. Las pantallas que dibuja el propio coche reciben la portada de la canción, sin tu glucosa. Otras apps de este móvil con acceso a las notificaciones pueden ver que Sukrara muestra la canción, y el color del rango de tu glucosa, pero no el valor ni la imagen que lo lleva. Sukrara no envía nada por internet para esto. | Android Auto (la app de Google) en este móvil y el coche al que está conectado |
| **Apps de este móvil** (Compartir con apps: avisos a apps, servidor xDrip+, API de Nightscout) | Cada lectura nueva (y el número del sensor) a las apps que elijas, una a una. Mientras está activado, el servidor xDrip+ deja que cualquier app de este móvil lea las últimas 24 horas de glucosa; la API de Nightscout (lecturas y tratamientos) necesita su secreto, y *También en este Wi-Fi* la sirve sin cifrar a los dispositivos de tu red de casa. Con Juggluco como fuente, Sukrara lo lee en el propio móvil. | Apps de este móvil; dispositivos de tu Wi-Fi si lo permites |
| **Fin del sensor en tu calendario** (Ajustes › Fin del sensor) | Un evento cuando termina el sensor, con su número. Por defecto, en el calendario propio de Sukrara en el móvil; si eliges el calendario de una de tus cuentas, esa cuenta lo sincroniza. | Tu calendario |
| **Copia de seguridad** (Ajustes › Copia de seguridad) | Tu clave para compartir, guardada como contraseña en el gestor de contraseñas que elijas, o mostrada como un código de recuperación protegido con tu propia contraseña. | Tu gestor de contraseñas |
| **Exportar datos** (Ajustes › Exportar datos) | Un archivo CSV de lecturas y tratamientos, guardado o compartido donde elijas. | Donde elijas |
| **Informar de un problema**, *Proponer una idea* (Ajustes › Ayuda y comentarios) | Tus palabras, las partes que dejes activadas y las imágenes que añadas, en tu propio correo o en otra app que elijas: [Informes que envías](#reports). | El desarrollador, o donde lo compartas |
| *Enviar comentarios* | Abre GitHub en tu navegador; *Enviar comentarios* sobre un sensor no probado rellena el modelo de tu móvil, las versiones de Android y de Sukrara y el tipo de sensor. No se envía nada salvo que lo envíes allí. *Enviar informe*, cuando Sukrara no puede leer una versión de MiniMed Mobile, abre el menú de compartir con las versiones de Sukrara y de MiniMed Mobile y los nombres de las comprobaciones que fallaron, nunca una lectura. | GitHub, si lo envías; donde compartas el informe |

Todo esto está desactivado hasta que lo actives, salvo la propia función de compartir: en cuanto la configuras se usan
los relays, y también el Bluetooth en cuanto alguien te sigue, porque así es como funciona compartir (Ajustes ›
Compartir › *Por internet* y *Por Bluetooth cerca* los desactivan). Todas las conexiones que hace Sukrara van cifradas
(`https` o `wss`), salvo las opcionales en tu propio móvil o en tu red de casa mencionadas arriba.

Sukrara nunca pide tu ubicación, tus contactos ni tus archivos. El micrófono solo se usa cuando lo tocas para decir un tratamiento. Android o macOS te
pregunta por él la primera vez; puedes quitárselo en los ajustes de Android para Sukrara › Permisos, o en Ajustes del Sistema del Mac › Privacidad y seguridad › Micrófono, y todo lo demás funciona igual. La cámara solo se usa para escanear un
código QR de invitación, en el móvil. El Bluetooth encuentra el sensor y los móviles cercanos, nunca tu ubicación. El
acceso a notificaciones solo se pide para MiniMed Mobile como fuente y para Omnipod 5, por las notificaciones de arriba, y
para Android Auto, para ver qué suena y pasarle los botones: para la música, Sukrara no lee ninguna notificación.

**Solo en la versión de GitHub** (no en la de Google Play): Sukrara pide a GitHub la lista de versiones de Sukrara una
vez al día (Ajustes › Acerca de › Actualizaciones, activado por defecto) y al abrir Acerca de, y descarga una
actualización de GitHub cuando la instalas; GitHub ve tu dirección IP, no se envía nada más.

<span id="reports"></span>

## Informes que envías

Un informe o una idea viaja en tu propio correo o en otra app que elijas. Sukrara nunca envía nada por su cuenta.

- **Qué.** Tus palabras, las partes que dejes activadas, las imágenes que añadas y tu dirección de correo. La app te lo enseña
  todo antes de enviarlo. Las partes nunca llevan un valor de glucosa, una cantidad de insulina, un nombre, un número de serie ni
  una contraseña; una imagen muestra todo lo que no tapes. Aun así, un informe dice algo de tu salud, aunque solo sea que usas un
  sensor de glucosa.
- **Para qué.** Para arreglar el problema y responderte. Lo aceptas al enviarlo. Si cambias de idea, escribe a
  **sukrara-support@a.mauri.app** y se elimina.
- **Quién lo lee.** Maurici Abad, el desarrollador de Sukrara. Herramientas de IA ayudan a leer los informes: Claude, de
  Anthropic. El correo a esa dirección pasa por Proton, el servicio de correo del desarrollador.
- **Cuánto tiempo.** Los archivos, 30 días después de cerrar el caso. Todo, 90 días después del último mensaje.
- **Tus derechos.** Pide verlo, corregirlo o eliminarlo en la misma dirección. También puedes reclamar ante la Agencia Española de
  Protección de Datos ([AEPD](https://www.aepd.es/)).
- **Menores de 14 años.** Pide a tu padre, tu madre o tu tutor que lo envíe.

## Las personas que te siguen

Reciben lo que compartes: lecturas, alertas, inicio y fin del sensor, tratamientos con notas, los ajustes que
replican, tu nombre y tu imagen. Su móvil o su ordenador guarda las lecturas sin límite de tiempo. Si les permites añadir
entradas, pueden enviarte tratamientos y notas. Quitar a alguien detiene lo que recibe a partir de ese momento; lo que
ya ha recibido se queda en su dispositivo.

## Sukrara para Mac

La app de Mac sigue a quien lleva el sensor: se conecta a los mismos relays y al móvil de quien lleva el sensor por
Bluetooth, y envía tu solicitud para seguir (con un nombre, por defecto el del ordenador, y una imagen), los mensajes
cifrados que mantienen el seguimiento en marcha (peticiones de claves nuevas y de lecturas perdidas) y, si se permite,
las entradas que añades, todo con cifrado de extremo a extremo.
*Juggluco en esta red*, cuando lo activas, lee la glucosa de Juggluco en tu red de casa: sin una dirección, lo busca en
las direcciones privadas de la red de casa, y envía un hash del secreto de la API de Juggluco si has puesto uno (http
sin cifrar, solo en la red de casa). La versión de GitHub (el dmg o Homebrew) lee la lista de actualizaciones de esta
web (`sukrara.mauri.app/appcast.xml`) una vez al día y cuando eliges *Buscar actualizaciones…*, y descarga una
actualización de GitHub; la versión de la App Store no hace ninguna de las dos cosas (la actualiza la App Store).
Guarda las lecturas sin límite de tiempo y tus claves en el Llavero del Mac, solo en ese Mac; nada va a iCloud.
También guarda qué lo detuvo las últimas veces, si alguna vez se cerró por un error, como en el móvil: nunca un valor de
glucosa ni un nombre, y nada lo envía. La cámara lee un código QR de invitación solo mientras el escáner está abierto: no se graba ni se envía nada.
El micrófono solo se abre cuando lo pulsas en *Añadir tratamiento*, hasta que dejas de hablar, cierras la ventana o suena una alerta. El Mac convierte tu voz en palabras por sí
solo, con el reconocimiento de voz de Apple en el propio dispositivo: ni el sonido ni las palabras se nos envían a nosotros, a Apple ni a nadie, ni se guardan.
La primera vez que usas un idioma puede que haya que descargar su modelo de Apple, si tú lo aceptas.

Las **apps de IA** de ese Mac, como ChatGPT y Claude, solo pueden preguntar a Sukrara cuando lo activas (Ajustes › Asistentes) y conectas cada
una. Lo que pregunta una va entonces a la empresa que hay detrás: la glucosa de ahora, o por qué no la hay, resúmenes de hasta 90 días con tu rango y las horas de tu noche, la insulina y los hidratos registrados de los últimos 3 días, el nombre de
la persona a quien sigues o de la fuente, como Dexcom Share, y que una bomba da insulina por sí sola, si es así. Nunca una nota ni la dirección de un sitio. La empresa lo guarda con su propia política de privacidad: en el chat y quizá en su memoria, que pueden usar otros chats. Tus ajustes allí dicen si puede
usarse para entrenar su IA. *Desconectar*, o el interruptor, lo termina al momento; lo que ya tienen lo eliminas allí, el chat y sus recuerdos. Si este Mac pasa a mostrar la glucosa de otra persona, se desactiva solo. Las mismas preguntas en Spotlight y Atajos se responden en el Mac, y no van
a ningún sitio salvo que preguntes a través de Siri, que Apple puede entonces procesar, o que un atajo tuyo las envíe. Cualquier app de ese Mac, también las de IA, puede ejecutar un atajo que hayas creado y leer su respuesta, aunque el interruptor esté desactivado.

## Sukrara para Windows

La app de Windows sigue a quien lleva el sensor: se conecta a los mismos relés y al móvil de quien lleva el sensor por
Bluetooth, y envía tu solicitud para seguir (con un nombre, por defecto el del ordenador, y una imagen), los mensajes
cifrados que mantienen el seguimiento en marcha (peticiones de claves nuevas y de lecturas perdidas) y, si se permite, los
tratamientos que añades, todo con cifrado de extremo a extremo. Cuando lee en su lugar una fuente en línea, se conecta a ese
servicio solo si lo eliges, y le envía lo que dice la tabla de arriba. La página de inicio de sesión de MiniMed es la de
Medtronic, en una ventana que lo olvida todo al cerrarse. *Juggluco en esta red* lo busca en las direcciones privadas de la red
de casa solo cuando pulsas *Buscar Juggluco*, y le envía un hash del secreto de su API si tiene uno (http sin cifrar, solo en
la red de casa). La cámara lee un código QR de invitación solo mientras el escáner está abierto: no se graba ni se envía nada.

Lee la lista de actualizaciones de esta web (`sukrara.mauri.app/appcast-windows.xml`) una vez al día, lo que puedes
desactivar en Ajustes › General › Actualizaciones, y cuando eliges *Buscar actualizaciones…*, y descarga una actualización de
GitHub. Los dos ven tu dirección IP; no se envía nada más.

Todo lo que guarda está en ese PC, en la carpeta `%LOCALAPPDATA%\Sukrara` de tu cuenta de Windows: las lecturas sin límite de
tiempo, los tratamientos, tus ajustes, el registro de diagnóstico y qué lo detuvo las últimas veces, si alguna vez se cerró
por un error. Nada los envía. Windows cifra tus claves y tus inicios de sesión para que solo tu cuenta de Windows en ese PC
pueda leerlos. La notificación de una alerta, con la glucosa, también puede verse en la pantalla de bloqueo, según los ajustes de
Windows, y se queda en la lista de notificaciones de Windows hasta que la quitas. Al desinstalar Sukrara, te pregunta si quieres eliminar también esa carpeta; si la dejas, estará ahí cuando la vuelvas a instalar.

**La versión de Microsoft Store** hace lo mismo con tres diferencias. No descarga nada: una vez al día, y cuando eliges *Buscar
actualizaciones…*, pregunta a la Microsoft Store de tu PC si hay una actualización, y Microsoft responde según su propia declaración de
privacidad. De esta web lee la misma lista una vez al día, y no lo puedes desactivar: solo para ver si puede que tu versión no te avise, y así
decírtelo. Esta web ve tu dirección IP; no se envía nada más. Lo guarda todo en su propia carpeta, `%LOCALAPPDATA%\Packages\MauriciAbad.Sukrara_0sjvswt6g0p1r`, que Windows elimina
cuando la desinstalas, sin preguntar. Y tiene widgets: si pones uno en el panel de widgets de Windows, Sukrara le da al panel una imagen con
tu glucosa, la gráfica y la hora de la lectura mientras el panel está abierto, y la retira cuando se cierra. El panel es de Microsoft.

Con las dos versiones en un PC, la que abres puede copiar las lecturas, los ajustes y los inicios de sesión de la otra, cuando dices que sí.

## Sukrara para iPhone

En esta prueba por invitación, Apple comparte con el desarrollador tu nombre y correo, datos de uso, informes de fallos y los comentarios que envíes por TestFlight. Evita incluir datos de salud en tus comentarios o capturas. Para salir, abre Sukrara en TestFlight y toca *Dejar de probar*.

Al iniciar sesión para escanear un sensor, Sukrara envía tu correo y contraseña a Abbott. Para volver a escanear guarda el identificador de la cuenta en el iPhone. Esta operación no guarda la contraseña ni activa la subida a LibreView.

Un sensor Libre 3 solo habla con una app que le muestra un certificado. Ese certificado no es de Sukrara,
así que no va en la app: antes de su primer sensor, el iPhone lo descarga, un archivo público, de `arweave.net`, o de
`turbo-gateway.com` si el primero no responde. Guarda el archivo y no vuelve a pedirlo. La petición no dice nada de ti ni de
tu sensor; quien lleva esa dirección ve tu dirección IP. Con cualquier otra fuente no se hace.

Si invitas a alguien a seguirte (Ajustes › Compartir), tu glucosa sale del iPhone como sale de Sukrara para Android: cifrada de
extremo a extremo y por los mismos relés públicos (la tabla de arriba, *Compartir con personas por internet*). Lo que sale:
lecturas, alertas, tratamientos y notas, el inicio y el final de tu sensor, cómo va tu fuente, los niveles y ajustes de la
gráfica que tus seguidores pueden usar, y el nombre y la imagen dibujada que eliges. Antes de dar acceso a la primera persona, y cuando ya no
te sigue nadie, no se envía nada de eso; los relés ven entonces solo tus invitaciones, la lista de seguidores y una copia
de ella, todo cifrado, y tu dirección IP. Las claves, los seguidores y los enlaces de las invitaciones sin usar están en el
llavero del iPhone, solo para este iPhone. Solo si dices que sí, tu clave para compartir, con tu nombre, va también a tu llavero de
iCloud, para que un iPhone nuevo tuyo pueda traer a tus seguidores: tu primera invitación lo pregunta, con el interruptor activado, y lo
cambias cuando quieras en Ajustes › Copia de seguridad; al desactivarlo se borra de allí. Apple la cifra de modo que solo tus propios dispositivos puedan leerla. Un código de recuperación, protegido con tu
contraseña, se crea solo cuando lo pides, y va donde tú lo pegues.

Esta versión no accede a Salud de Apple ni lee plumas de insulina por NFC.

Las versiones de prueba también pueden enviar tu glucosa, tu insulina, tus hidratos y tus notas a LibreView (Ajustes › Compartir con apps ›
LibreView). Al iniciar sesión para subir datos, empieza el envío de lo que hayas elegido. Desactiva la subida en esa misma pantalla para detenerla sin dejar de leer el sensor. Lo que se envía, a Abbott: tu correo y contraseña de LibreView al
iniciar sesión; después, la glucosa de un sensor que lee este iPhone, con su hora (y por tanto tu zona horaria) y su tendencia, el inicio y
el número del sensor, la insulina, los hidratos y las notas que registras, un identificador de dispositivo hecho a partir de tu correo, y
el nombre y la fecha de nacimiento que ya tiene tu cuenta de LibreView. Mientras la app Libre lee tu sensor solo van la insulina, los
hidratos y las notas, con un identificador de dispositivo al azar. Tú eliges qué se envía. Tu correo y tu contraseña están en el llavero del iPhone, solo para este iPhone, hasta que tocas
*Cerrar sesión*; lo que tiene LibreView se queda en tu cuenta.

Las versiones de prueba también pueden subir datos a tu propio sitio de Nightscout y a tu cuenta de Tidepool (Ajustes › Compartir con apps). Las dos
subidas están desactivadas hasta que las activas. Lo que se envía, y a quién, es lo que dice la tabla de arriba de *Subida a Nightscout* y *Subida a Tidepool*, con la
batería del iPhone en lugar de la del móvil. Tu token o secreto de la API, la sesión de Tidepool y el correo de la cuenta están en el llavero
del iPhone, solo para este iPhone, hasta que tocas *Quitar sitio de Nightscout* o *Cerrar sesión* (el correo se queda, para que puedas volver a
iniciarla); tu contraseña de Tidepool no se guarda. Lo que ya recibieron se queda allí.

## Sukrara para Garmin

La esfera, la app de reloj y el campo de datos reciben lo que muestran solo de Sukrara para Android en el móvil con el
que está emparejado el reloj, a través de Garmin Connect (la tabla de arriba, *Sukrara en tu reloj Garmin*), y solo le
devuelven a él los tratamientos que registras y los silencios que pones en la app de reloj. No hablan con ningún
servidor, ni nuestro ni de nadie, y no tienen cuenta, analíticas ni anuncios; el desarrollador no recibe nada de ellas.
En el reloj guardan los últimos datos que envió el móvil (así, tras reiniciar se ven al momento, envejeciendo) y,
mientras el móvil está fuera de alcance, lo que registraste hasta que el móvil lo tiene; quitar la app del reloj lo
borra. La esfera lee los datos de tu propio reloj para sus campos y tus horas de dormir y despertar para el modo noche:
eso se queda en el reloj. Garmin Connect, la tienda Connect IQ y tu cuenta de Garmin son de Garmin, con
[la política de privacidad de Garmin](https://www.garmin.com/es-ES/privacy/connect/policy/); una actividad con la
glucosa del campo de datos va a tu cuenta de Garmin como el resto de la actividad (el ajuste *Registrar la glucosa*
del campo lo desactiva).

## Sukrara para Pebble

Las esferas y la app de reloj reciben lo que muestran solo de Sukrara para Android en el móvil con el que está emparejado el
reloj (la tabla de arriba, *Sukrara en tu Pebble*), y solo le devuelven datos a él. No pueden usar internet y no tienen cuenta,
analíticas ni anuncios; el desarrollador no recibe nada de ellas. En el reloj guardan los últimos datos que envió el móvil y,
mientras el móvil está fuera de alcance, lo que registraste hasta que el móvil lo tiene; quitarlas del reloj lo borra. El plugin
guarda su clave dentro de la app Pebble hasta que lo desconectas.
La app Pebble, la tienda de Pebble y una cuenta de Pebble son de Core Devices, con
[la política de privacidad de Pebble](https://repebble.com/privacy): con ellas su fabricante puede saber qué apps tienes en el reloj, las de Sukrara
entre ellas. Gravel es [de otro autor](https://github.com/david-cant-code/pebble-app-degoogled).

## Cuánto dura cada cosa y cómo borrarla

- **En tu móvil u ordenador:** lecturas sin límite de tiempo, tratamientos hasta que los borres. Si borras un tratamiento,
  también se borra para tus seguidores y en LibreView, Tidepool y Nightscout. Desinstala la app para borrarlo todo,
  claves incluidas; en un PC, elimina también [la carpeta de Sukrara](#sukrara-para-windows). *Dejar de seguir*, en el dispositivo de un seguidor, borra de ese dispositivo lo que ha recibido de
  ti.
- **En los relays:** cada mensaje lleva una caducidad, tras la cual los relays lo borran: las lecturas en directo y las
  alertas, tras 1 hora; el historial de lecturas, tras 7 días; los tratamientos, los ajustes y la lista de seguidores,
  tras 30 días; la copia de seguridad cifrada de tu configuración de compartir, tras 90 días. Sukrara no envía
  solicitudes de borrado aparte; los relays que gestionan otros deciden cómo respetan la caducidad.
- **LibreView, Tidepool, Nightscout:** lo que se subió se queda en tu cuenta de ese servicio después de cerrar sesión;
  bórralo allí.
- **Gestor de contraseñas, calendario, Health Connect, archivos exportados:** son tuyos; bórralos allí.

El desarrollador solo guarda lo que le envías en un informe o una idea ([cuánto tiempo](#reports)); del resto, por nuestra
parte no hay nada que borrar. Escribe a la
dirección de arriba si tienes alguna pregunta.

## Menores

Sukrara no recoge nada de nadie por su cuenta, menores incluidos. El padre o la madre que configura Sukrara en el móvil de un menor
decide cuáles de las funciones anteriores están activadas.

## Esta web

sukrara.mauri.app es un sitio estático en GitHub Pages, sin analíticas ni cookies; GitHub lo sirve y ve tu dirección
IP. Todo lo que muestra, fuentes y búsqueda incluidas, viene del propio sitio: no se contacta con ningún otro servicio.
La búsqueda funciona en tu navegador, la página de invitación lee la invitación solo en tu navegador, y tu navegador
recuerda el tema que eliges y si has cerrado el aviso de idioma (en su almacenamiento local, nunca se envía). Los
botones de descarga obtienen los archivos de GitHub.

## No es un producto sanitario

Sukrara no es un producto sanitario y no diagnostica, trata, cura ni previene ninguna enfermedad o afección. FreeStyle
Libre y LibreView son marcas comerciales de Abbott; Dexcom, de Dexcom, Inc.; MiniMed y CareLink, de Medtronic; y Omnipod, de Insulet. Sukrara no tiene
ninguna vinculación con ellas ni cuenta con su respaldo.
