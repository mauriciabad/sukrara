# Sukrara missing from Android Auto?

[Español](#español)

Use your phone while parked and disconnected from the car. Keep Sukrara installed so it can continue monitoring and delivering alerts. There is no need to reset Android Auto, clear app data or reconnect the sensor.

**Try your existing installation first.** A GitHub install has worked without root in a car. The same car can give different results with different phones. If Full area already works, leave the installation alone.

## Check the launcher first

1. In **Sukrara → Settings → About**, check the version. The car app starts at 0.30.0. GitHub has Full area from 0.31.0. The Play version uses Compact.
2. In your **phone settings**, search for **Android Auto**, then open **Customise launcher**. If Sukrara is listed, tick it and reconnect. If you used *Sukrara car lab*, disable that separate prototype in your phone’s app settings. It can show simulated readings. Hiding its icons only in the launcher can bring them back after a reset. Keep **Sukrara** itself enabled.
3. In **Sukrara → Settings → Android Auto**, enable **Glucose in the Android Auto app**. On GitHub builds, choose **Full area**. If the car covers the time, or the icon opens but the graph won't load, choose **Compact** while parked. If the icon is missing, neither layout can start.
4. Once connected, check that the phone’s **Very low** and **Low** test alerts can be heard. Stop if either is inaudible. Compare the units, reading time, value and trend against the phone, then check a new reading. Never use a frozen picture as a current reading.

[Google checks where car apps were installed from](https://developer.android.com/training/cars/testing#unknown-sources). Android Auto’s *Unknown sources* switch does not cover this type of app. A file update can change the install record again. The music cover has its own setting and works independently.

## Already using root?

**Recommended for regular use** — use a supported Play installation when it offers the view you need. If the store offers no compatible update, keep the current installation. Never uninstall to switch editions.

In a [parked test](https://github.com/mauriciabad/sukrara/issues/459#issuecomment-8308428639), Android Auto accepted the same GitHub APK after the installation record changed. The app opened beside Maps without a module. A later update can change that record again.

**Leave AA Next 1.0.6 disabled.** If the [settings bridge fails](https://github.com/rushiranpise/aa-next/blob/v1.0.6/app/src/main/java/io/github/rushiranpise/aanext/Entry.kt#L1493-L1509), its [defaults](https://github.com/rushiranpise/aa-next/blob/v1.0.6/app/src/main/java/io/github/rushiranpise/aanext/Prefs.kt#L42-L45) can turn on *Always parked* even after you switched it off.

[AA Next](https://github.com/rushiranpise/aa-next) is an independent project. It changes Android Auto for other apps too. Sukrara does not include it, require it, install it, update it or grant it root. It has not been verified with Sukrara in a vehicle.

- **Check compatibility first.** Find the Android Auto version at the bottom of its phone settings. The [18.2 notes](https://github.com/rushiranpise/aa-next/blob/v1.0.6/README.md) and [18.3 releases](https://github.com/rushiranpise/aa-next/releases) cover different host versions. Only use an upstream version that supports your exact setup. Do not downgrade Android Auto.
- **Review every switch before enabling a module.** Several unrelated changes [start enabled](https://github.com/rushiranpise/aa-next/blob/v1.0.6/app/src/main/java/io/github/rushiranpise/aanext/Prefs.kt). The relevant option is **Sideloaded car apps**. Leave all other changes off, especially *Always parked*, opening arbitrary phone apps, notification changes and navigation overrides. If you cannot keep normal driving restrictions and alerts, leave the module disabled.
- Use only the Android Auto scope in an existing supported LSPosed or Vector setup. Leave Sukrara, System UI and other apps outside this module's scope. Disconnect before restarting Android Auto. Check **Customise launcher** again. A visible icon cannot guarantee that the host accepts Full area.
- **After updates**, check the upstream compatibility notes and repeat the parked checks. Let the module maintainer supply module updates. Never give an installer access to your glucose, notifications or sensor for this.
- **Undo** by disabling the module in its manager while disconnected, restarting Android Auto, then checking the launcher, Maps and phone alerts again. Leave Sukrara running.

## Español

**Prueba primero la versión que tienes.** Se ha visto funcionar la versión de GitHub sin acceso root. El resultado puede variar entre móviles incluso en el mismo coche. Si ya funciona Área completa, conserva la instalación.

Con el coche aparcado, desconecta el móvil del coche. Mantén Sukrara instalada para que pueda seguir vigilando la glucosa y avisándote. No hace falta borrar datos, reiniciar la configuración de Android Auto ni volver a conectar el sensor.

1. En **Sukrara → Ajustes → Acerca de**, comprueba la versión. La app del coche está disponible desde la 0.30.0. GitHub incluye Área completa desde la 0.31.0. La versión de Google Play usa Compacta.
2. Busca **Android Auto** en los ajustes del móvil y abre **Personalizar menú de apps**. Si aparece Sukrara, márcala y vuelve a conectar el móvil. Si usaste *Sukrara car lab*, desactiva ese prototipo en los ajustes de aplicaciones del móvil. Puede mostrar lecturas simuladas. Si solo ocultas sus iconos, podrían volver al restablecer Android Auto. Mantén activada la app **Sukrara**.
3. En **Sukrara → Ajustes → Android Auto**, activa la glucosa en la app del coche y, en la versión de GitHub, elige **Área completa**. Si el coche tapa la hora o la app se abre sin mostrar la gráfica, elige **Compacta** con el coche aparcado. Cambiar de vista no hace aparecer el icono.
4. Con el coche conectado, comprueba que se oyen las alertas de prueba de glucosa muy baja y baja del móvil. Si no oyes alguna, detén la prueba. Compara la unidad, la hora, la glucosa y la flecha con el móvil. Espera otra lectura y vuelve a comparar. Una imagen congelada puede mostrar un valor antiguo.

[Google comprueba el origen de la instalación](https://developer.android.com/training/cars/testing#unknown-sources). El ajuste de orígenes desconocidos de Android Auto no se aplica a este tipo de app. Actualizar desde un archivo puede cambiar el origen registrado. La portada de la música funciona por separado.

### Si ya tienes acceso root

**Para el uso habitual recomendamos** la versión de Google Play cuando ofrezca la vista que necesitas. Si no hay una actualización compatible, conserva tu instalación. No desinstales Sukrara para cambiar de versión.

En una [prueba con el coche aparcado](https://github.com/mauriciabad/sukrara/issues/459#issuecomment-8308428639), Android Auto aceptó el mismo APK de GitHub tras cambiar el registro de instalación. La app se abrió junto a Maps sin ningún módulo. Una actualización posterior puede volver a cambiar ese registro.

**Deja desactivada la versión 1.0.6 de AA Next.** Si [falla la lectura de los ajustes](https://github.com/rushiranpise/aa-next/blob/v1.0.6/app/src/main/java/io/github/rushiranpise/aanext/Entry.kt#L1493-L1509), los [valores predeterminados](https://github.com/rushiranpise/aa-next/blob/v1.0.6/app/src/main/java/io/github/rushiranpise/aanext/Prefs.kt#L42-L45) pueden activar *Always parked* aunque lo hayas desactivado.

[AA Next](https://github.com/rushiranpise/aa-next) es un módulo externo para pruebas con el coche aparcado. Afecta a otras apps de Android Auto. Sukrara no lo instala ni lo actualiza. No hemos comprobado su funcionamiento con Sukrara en un coche.

- Mira la versión al final de los ajustes de Android Auto. Comprueba la compatibilidad exacta con las [notas para 18.2](https://github.com/rushiranpise/aa-next/blob/v1.0.6/README.md) o las [versiones para 18.3](https://github.com/rushiranpise/aa-next/releases). No instales una versión anterior de Android Auto.
- Revisa todos los ajustes antes de activar el módulo. Hay [varias opciones activadas de inicio](https://github.com/rushiranpise/aa-next/blob/v1.0.6/app/src/main/java/io/github/rushiranpise/aanext/Prefs.kt). La opción pertinente es **Sideloaded car apps**. Desactiva las demás, sobre todo *Always parked*, la apertura de apps del móvil y los cambios de notificaciones y navegación. Si no puedes mantener las restricciones de conducción y las alertas, deja el módulo desactivado.
- Si ya usas LSPosed o Vector, limita este módulo a Android Auto. No incluyas Sukrara, la interfaz del sistema ni otras apps. Desconecta el coche antes de reiniciar Android Auto. Comprueba de nuevo la lista de apps. Que aparezca el icono no garantiza que funcione Área completa.
- Tras cada actualización, revisa la compatibilidad y repite las pruebas. Obtén las actualizaciones del módulo de su autor. Para esto, ningún instalador necesita acceder a tu glucosa, tus notificaciones ni tu sensor.
- Para deshacer los cambios, desconecta el coche, desactiva el módulo en su gestor y reinicia Android Auto. Comprueba la lista de apps, Maps y las alertas del móvil. Mantén Sukrara en marcha.
