# YungaTube 🎬

Aplicación Android independiente, gratuita y sin cuenta de Google. El código está publicado bajo GPL-3.0-or-later.

## Novedades v0.9.6: gestos de brillo y volumen opcionales

- En pantalla completa, deslizar ya no cambia el brillo ni el volumen: así puedes bajar las notificaciones o mirar la hora sin tocar nada.
- Si te gustan esos gestos, actívalos en ⚙ Configuración → General → «Gestos de brillo y volumen». Aun activados, no responden si empiezas a deslizar desde el borde de arriba o de abajo de la pantalla.

## Novedades v0.9.5: elige el color de la app

- Nueva opción ⚙ Configuración → General → **Color de la app**, con 11 colores: Verde, Azul, Celeste, Turquesa, Morado, Rosa, Rojo, Naranja, Ámbar, Café y Grafito.
- El color se usa en la pestaña activa, los filtros y botones seleccionados, los interruptores, los botones de los avisos, la barra de carga, la barra de «seguir viendo», la barra de progreso del reproductor y de los Shorts, y el borde de selección en la TV. En modo oscuro se usa un tono más claro del mismo color.

## Novedades v0.9.4: limpieza de actualizaciones

- Cuando la nueva versión ya está instalada, la app borra sola el archivo de la actualización descargada (unos 7 MB), así no se acumula espacio ocupado en el teléfono.

## Novedades v0.9.3: logos de los canales

- Los canales importados de Google Takeout llegaban solo con nombre (por eso se veía la inicial). Ahora la app descarga sus logos en segundo plano y los guarda; en «Seguidos» van apareciendo solos, de a poco.
- Los videos de tus canales en «Seguidos» y «Para ti» también muestran el logo del canal.

## Novedades v0.9.2: Configuración como página

- ⚙ Configuración ahora es una página completa, como en YouTube, con secciones: General (tema, reproducción automática, ventana flotante y SponsorBlock con interruptores), Suscripciones e historial (importar suscripciones, borrar historial), Fuente de videos, Actualizaciones y Acerca de.
- Al volver, la pantalla principal se actualiza sola si cambiaste el tema, la fuente o importaste canales.

## Novedades v0.9.1: Shorts deslizables

- En el teléfono, el botón **Shorts** abre los Shorts a pantalla completa, como en TikTok, Reels o YouTube: desliza hacia arriba para el siguiente y hacia abajo para el anterior. Cada Short se repite en bucle.
- Toca para pausar; toca dos veces para darle «Me gusta» (se guarda en Favoritos). A la derecha: Me gusta, Compartir, Canal y Ver completo.
- El siguiente Short se prepara mientras ves el actual y, al acercarte al final, cargan más.
- Los Shorts de la página de un canal también se abren así. En la TV: ▲ ▼ cambian de Short y OK pausa.

## Novedades v0.9.0: «Para ti» e importar suscripciones

- Nueva sección **Para ti** (primera en Inicio): mezcla lo que YouTube recomienda junto a los videos que viste hace poco con lo nuevo de tus canales, y da prioridad a los canales que más ves. No repite lo que ya viste y no pone más de dos seguidos del mismo canal. Todo se calcula en el teléfono, sin cuenta de Google.
- **Importar suscripciones de YouTube** (⚙ Configuración o la pestaña Seguidos): elige el .zip de Google Takeout, el `subscriptions.csv` que trae dentro o la exportación de NewPipe (.json). Los canales importados alimentan Seguidos, Shorts y Para ti.

## Novedades v0.8.3: Shorts arreglados

- La sección Shorts ya muestra contenido: YouTube esconde los Shorts de la búsqueda en un formato que la app descartaba, así que ahora se toman de la pestaña «Shorts» de tus canales seguidos (y de canales populares en español), mezclados.
- Al bajar, siguen cargando más Shorts (solo videos cortos, de hasta 3 minutos).

## Novedades v0.8.2: actualizador más claro

- El aviso de nueva versión muestra cuánto pesa la descarga.
- Ventana de progreso dentro de la app: barra, porcentaje, MB descargados de MB totales, velocidad y tiempo restante.
- Si la descarga espera conexión o Wi-Fi, lo dice («Esperando conexión… seguirá sola»), y si no avanza en 45 s, avisa.
- Errores en español («Sin conexión con GitHub, revisa tu Wi-Fi o datos»), con botón «Reintentar». La búsqueda reintenta sola 3 veces y espera más antes de rendirse.
- Al cancelar o volver a intentar se borra la descarga atascada anterior.

## Novedades v0.8.1

- Nueva sección **«La India María»** en el inicio: reúne las películas completas (45 min o más) de varias búsquedas y sigue cargando más al bajar.
- Títulos en español: la app pedía a YouTube el idioma «es-EC», que YouTube no reconoce, y respondía en inglés. Ahora usa «es-419» (español de Latinoamérica); con Invidious también se pide español.

## Novedades v0.8.0: actualizar desde la app

- ⚙ Configuración → «Buscar actualizaciones»: descarga la nueva versión e instala encima con un toque. La app también lo revisa sola al abrirse (cada 6 h).
- La primera vez Android pide permitir que YungaTube instale sus actualizaciones; después solo hay que confirmar «Actualizar».
- Cada compilación firmada se publica en GitHub Releases (`build-N`); la app comprueba la huella SHA-256 del APK y Android verifica que la firma sea la misma.

## Novedades v0.7.1

- Búsqueda, temas del inicio y Shorts cargan más resultados sin fin al desplazarte (página 2, 3…), como en YouTube.
- TV: el reproductor ya no muestra el borde verde ni el botón ⌄; solo se ve el video.

## Novedades v0.7.0: versión para TV box y Android TV

- La misma APK detecta si se ejecuta en una TV y se adapta sola; en el celular no cambia nada.
- Aparece en la pantalla de inicio de Android TV / Google TV con su propio banner.
- Control remoto: el elemento seleccionado se marca con un borde verde; inicio en cuadrícula de 4 columnas (Shorts en 6).
- Reproductor con el control: ← → retrocede/adelanta 10 s, OK pausa o reanuda, ↑ (o Menú) abre Funciones (calidad, subtítulos, videos relacionados, siguiente video, ir al canal), ↓ muestra los controles, Atrás vuelve.

## Novedades v0.6.0: funciones tipo Premium y modo oscuro

- **Saltar patrocinios (SponsorBlock):** omite automáticamente los anuncios dentro del video, la autopromoción y los recordatorios de «suscríbete». Funciona también en segundo plano y en el mini reproductor. Se puede desactivar en ⚙ Configuración. Solo se envían 4 caracteres del hash del video, no el video que ves.
- **Gestos:** doble toque a la izquierda o derecha del video para retroceder/adelantar 10 s. En pantalla completa: desliza en el lado izquierdo para el brillo, en el derecho para el volumen, y pellizca para llenar la pantalla.
- **Reproducción automática y cola:** al terminar un video empieza el siguiente (tu cola → la lista → el sugerido, con 5 s para cancelar). Usa «≡ Reproducir a continuación» en el menú ⋮ de cualquier video. Se desactiva en ⚙ Configuración.
- **Subtítulos:** botón «CC» bajo el video con todas las pistas (también automáticas) y «Traducir automáticamente al español». La app recuerda tu elección.
- **Modo oscuro:** ⚙ Configuración → Tema (según el sistema, claro u oscuro).

## Novedades v0.5.1: video que no se congela

- Motor de extracción actualizado a NewPipeExtractor v0.27.1 (descifrado de firma «n» actualizado: evita que YouTube limite la velocidad y el video se quede cargando).
- Vigilante de imagen congelada: si el audio sigue pero no llegan cuadros de video, el reproductor se reinicia en el mismo punto; si vuelve a pasar, baja la calidad automáticamente.
- Vigilante de carga: si un video se queda cargando más de 14 s (20 s en directos), prueba otro formato.
- Calidad inicial a 30 fps (los 60 fps cuestan más al teléfono y se congelaban en algunos equipos).

## Novedades v0.5.0: canales, mini reproductor y actualizaciones sin desinstalar

- **Canales:** toca la foto o el nombre del canal (en la lista, en el reproductor o «◉ Ir al canal» en ⋮) para abrir su página con banner, suscriptores, descripción y botón Suscribirse. Secciones **Videos, Shorts, En vivo y Listas**, con carga infinita al desplazarte.
- **Listas de reproducción:** abre cualquier lista del canal, pulsa «▶ Reproducir todo» y los videos siguientes se reproducen solos («Siguiente en la lista»).
- **Mini reproductor:** arrastra el video hacia abajo (o pulsa ⌄ / Atrás) y se encoge en una ventanita en la esquina inferior derecha. El video sigue sonando mientras navegas; puedes moverla a la izquierda o derecha, pausarla, cerrarla con ✕ o tocarla para volver a pantalla completa.
- **Seguidos:** arriba aparecen tus canales; tócalos para entrar a su página.
- **Icono:** se reparó el logo de YungaTube (el archivo estaba dañado y Android mostraba el icono gris genérico) y se añadió icono adaptativo.
- **Actualizaciones encima de la misma app:** el número de versión sube solo en cada compilación (`versionCode` = 1000 + número de ejecución de GitHub Actions). Con el secret `YUNGATUBE_SIGNING_BUNDLE` configurado, instala siempre el artefacto **YungaTube-firma-estable**: cada nueva versión se instala encima sin desinstalar y conserva tus datos.

## Novedades v0.4.0: nueva interfaz y reproducción más fiable

- **Interfaz renovada** al estilo de las apps de video habituales: fondo blanco, miniaturas a todo el ancho con duración, avatar del canal, vistas y fecha; chips de temas; búsqueda desde la lupa de la barra superior; barra inferior limpia.
- **Shorts** en cuadrícula vertical de dos columnas.
- **Pantalla de video** con título, «…más» para la descripción, fila del canal con «Suscribirse», fila deslizable de acciones (Guardar, Ver después, Compartir, Descargar, Temporizador, Calidad, Velocidad, Solo audio, Flotante, Funciones), botón de pantalla completa y lista «A continuación».
- **Corregido «solo se escucha el audio»**: ya no se eligen pistas AV1/VP9 que muchos teléfonos no pueden decodificar (solo H.264), y «Solo audio» nunca se elige por defecto.
- **Carga más rápida**: el video HD y el audio se reproducen mediante DASH con peticiones por rangos al estilo de NewPipe, que YouTube no ralentiza; el reproductor empieza con 1 s de búfer; la información de un video se reutiliza 40 min al volver a abrirlo. Calidad por defecto: 720p.
- **Directos corregidos**: se reproducen por HLS desde el punto en vivo, con insignia «EN VIVO»; no guardan progreso ni permiten cambiar velocidad o descargar.

## Novedades v0.3.6: más rápida y cómoda

- **Inicio no se recarga al volver de un video**: los resultados se guardan en memoria 10 minutos y se conserva la posición de desplazamiento. El botón ⟳ fuerza una recarga.
- **Recuerda tu calidad y velocidad preferidas** entre videos.
- **Botón Atrás** en búsquedas u otras pestañas vuelve a Inicio en lugar de cerrar la app.
- **Menú ⋮ mejorado**: muestra si el video ya está en Favoritos o Ver después (permite quitarlo), y añade «Quitar de Continuar viendo» y «Compartir».
- **Suscripciones más rápidas**: los canales se consultan en paralelo y sus videos se intercalan.
- **Menos memoria** en miniaturas (caché por tamaño y formato RGB_565).
- Si una fuente falla, el reproductor prueba la siguiente **sin volver al inicio del video** y sin saltar a «Solo audio».
- La versión mostrada se lee de la app instalada; se corrigió el texto «\n» visible en «Información de versión».
- La APK de prueba mantiene el mismo identificador (`com.yunga.yungatube.revision35`), así que se actualiza encima de la 0.3.5 conservando tus datos si la firma coincide.

## Novedades v0.3.5: logo, verde claro y Continuar viendo

- Logo proporcionado por el usuario en cabeceras y como icono de la APK.
- Interfaz rediseñada en tonos verde menta, fondos claros, texto oscuro y controles legibles.
- El avance de reproducción se guarda en almacenamiento local cada 4 segundos desde MediaSessionService, incluso si la pantalla del video se cierra y el audio continúa en segundo plano.
- Al abrir nuevamente el mismo video, la reproducción salta automáticamente al último punto guardado.
- «Continuar viendo» en la biblioteca y en una fila destacada de Inicio, con barra de avance.
- Cuando termina un video, se elimina de «Continuar viendo».
- **Nota:** al tratarse de una nueva instalación de prueba con otra ID, no puede leer el historial de una APK previa; el avance comienza a guardarse en esta versión.
- La firma de GitHub Actions de la APK de prueba es temporal. No desinstales versiones anteriores si quieres conservar datos antiguos.

## Controles recuperados y siempre visibles (v0.3.5)

- **☾ Funciones** ahora aparece en la barra superior al abrir un video: abre un menú de temporizador, calidad, velocidad, ventana flotante, solo audio, descargas, Ver después, favoritos y reproducción en segundo plano.
- Los mismos controles aparecen en una **cuadrícula de dos columnas** debajo del título; el temporizador ocupa una fila completa.
- Pantalla de inicio y reproductor muestran **0.3.5** de forma visible para que no confundas una instalación anterior con la nueva.
- Ajustes → «Información de versión y funciones» muestra el identificador de paquete instalado.
- La APK 0.3.5 de prueba usa **un identificador exclusivo de esta revisión**, evitando conflictos de firma con tus instalaciones anteriores. La versión 0.3.5 sigue siendo una **aplicación separada** (`com.yunga.yungatube.revision35`) y no sustituye la app anterior ni conserva su biblioteca automáticamente. GitHub Actions usa una firma debug que puede cambiar en cada compilación.

## Solución a «El paquete no es válido»

Las versiones iniciales eran APK de depuración generadas por GitHub Actions. Cada runner podía crear una **clave de firma distinta**. Android no permite actualizar una app con la misma ID de paquete y firma distinta; no basta con subir el número de versión.

### Lo que corregimos

- APK de prueba: ID `com.yunga.yungatube.revision35`, etiquetada **YungaTube Prueba**. Se genera siempre y se instala sin reemplazar ninguna de las antiguas.
- APK de uso diario: ID `com.yunga.yungatube.estable`, etiquetada **YungaTube**. Se firma con un **certificado permanente** configurado mediante un secreto privado en GitHub.
- La primera instalación estable aparece en paralelo a las versiones antiguas, sin borrarlas. Todas las APK **estables siguientes** usarán la misma clave, por lo que podrás actualizarlas normalmente.
- El repositorio público NO contiene el archivo JKS privado ni su contraseña.

### Un único paso privado para activar futuras actualizaciones

El propietario debe configurar **una sola vez** un secreto del repositorio:

1. Abre **Settings > Secrets and variables > Actions > New repository secret**.
2. En **Name**, escribe `YUNGATUBE_SIGNING_BUNDLE`.
3. En **Secret**, pega el valor del archivo privado `YungaTube_VALOR_SECRETO_GITHUB.txt` entregado directamente al propietario. No se debe subir dicho archivo ni la clave JKS al repositorio.
4. Pulsa **Add secret**.
5. Abre **Actions > Build Android APK > Run workflow**.
6. En **Artifacts**, descarga **YungaTube-firma-estable** (NO el que dice «PRUEBA»). Extrae `app-release.apk` del ZIP e instálalo.

Conserva una copia privada del JKS y de la contraseña. **Perderlos impide firmar actualizaciones para quienes ya tengan instalada la aplicación estable.**

### Si ya tenías una APK de prueba instalada

La firma antigua NO se puede recuperar de un APK. Por tanto, no puede instalarse una actualización encima de esas versiones sin tener la clave privada que firmó la instalación. Puedes **conservar tu app antigua** y instalar YungaTube estable en paralelo; tus favoritos e historial antiguos seguirán en la app antigua, pero todavía no se transferirán automáticamente a la nueva. ¡No desinstales la versión antigua si necesitas esos datos!

El archivo descargado de GitHub Actions es un ZIP; debes **extraer el APK** que tiene dentro antes de abrir el instalador Android. No trates de instalar el ZIP.

### Funciones
Inicio con miniaturas, búsqueda, Shorts, suscripciones locales, favoritos, Ver después, historial, descargas cuando el formato lo permite, reproducción en segundo plano, pantalla flotante, calidad y velocidad configurables.

**Temporizador para pausar:** al reproducir, entra en «☾ Temporizador», selecciona 5, 10, 15, 30, 45 o 60 minutos, o elige un tiempo personalizado de 1 a 240 minutos. Puedes ver el tiempo restante y cancelar la cuenta atrás.

### Limitaciones
No se garantiza que todos los videos de YouTube funcionen. NewPipeExtractor e Invidious pueden fallar tras cambios de YouTube. No incluye membresía YouTube Premium ni sincronización de cuentas de Google. El modo de desarrollo es para pruebas y **no garantiza actualizaciones**.

## Compilar localmente
Java 17, Gradle 8.11.1, Android SDK 35, Media3 y NewPipeExtractor. `gradle :app:assembleDebug` genera la APK de prueba. Para release necesita la variable de entorno `YUNGATUBE_SIGNING_BUNDLE` con el JSON del secreto privado.

## Licencias
YungaTube: GPL-3.0-or-later, por la dependencia de [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor). Consulta [LICENSE](LICENSE).
