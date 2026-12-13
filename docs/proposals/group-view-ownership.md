# Propuesta: ownership compartido de las views de grupo

Estado: **propuesta aplazada** (decidida el 2026-12-05, sin implementar).

## Contexto

Las views de grupo (hoy, guilds de WoW: retail, Classic y Forever; `extraArguments.isGuild: true`) se van a
limitar a **una por grupo y juego** (en Classic, una por grupo, juego y modo). La solución interina, que se hace antes
que esta propuesta, es:

- `POST /api/views` de un guild que ya tiene view → `409 GUILD_ALREADY_TRACKED`, con el id de la view existente en
  `detail`.
- `POST /api/entities/groups/exists` devuelve el grupo y `viewId` (o `null`) para avisar antes de crear. Se añadió en
  8.6.0 (#184) y sustituye a `POST /api/entities/exists/guild`, que queda deprecated hasta que los frontends migren.
- Las views de grupo son siempre públicas.
- La clave de `wow_guilds` pasa a ser `(blizzard_id, game, mode)`. `mode` es `DEFAULT` en retail y Forever; en Classic
  es el modo de la view (8.6.0, #184), así que la misma guild puede tener una view en cada modo de Classic.

**El problema que deja la solución interina:** la view de un grupo es de quien la creó primero. Si esa persona la
borra, todos los demás la pierden:

- Los enlaces dejan de funcionar, porque la view recreada tiene otro id.
- Al borrarla se borran las entidades que ya no están en ninguna view (`EntitiesEventProcessor`), así que hay que
  resolver el roster y sincronizar a todos los miembros otra vez. En retail son cientos de llamadas a Blizzard por el
  filtro de mythic+.
- Quien la creó primero decide por todos.

De momento se acepta: si alguien borra una view de grupo, hay que recrearla.

## Propuesta

Una view puede tener **varios owners**. Quien intenta crear la view de un grupo que ya existe **se une como owner**.
"Borrar" una view de grupo significa **dejar de ser owner**, y la view solo se borra de verdad cuando se va el último.
En una view de grupo, ser owner significa mantenerla viva, no editarla: nadie la edita (decisión 1).

### Decisiones tomadas

1. **Una view de grupo no se edita por la API.** Su roster sale del grupo, su nombre es el que se puso al crearla y
   siempre es pública. `PUT`, y `PATCH` con `name` o `entities`, responden `400 GUILD_VIEW_NOT_EDITABLE` a cualquiera,
   también con `editAnyView`; `PATCH` solo puede cambiar `featured`. Si un owner pudiera editarla, cualquiera que se
   uniese decidiría por todos, que es el problema que la propuesta quiere resolver. *(Se descartó poner como nombre
   el del grupo: los grupos se guardan en minúsculas.)*
2. **Unirse cuenta para el límite de views del usuario** (`maxNumberOfViews` de su rol). Si ya está en el límite, la
   respuesta es `400 TOO_MANY_VIEWS`, igual que al crear.
3. **Los owners viven en una tabla para todas las views**, no solo para las de grupo. Las views normales tienen
   exactamente un owner.
4. **La API sustituye `owner` por `owners`** en las respuestas. Es un cambio que rompe a los clientes, y es a propósito
   para que el modelo quede limpio. *(Confirmado.)*
5. **No te puedes unir a una view de la que ya eres owner:** `409 ALREADY_VIEW_OWNER`, con el id de la view en
   `detail`.
6. **Orden de los errores al crear o unirse:** primero que la petición sea válida (sin ella no se puede buscar el
   grupo), después `ALREADY_VIEW_OWNER` (si ya eres owner, el resto da igual) y por último `TOO_MANY_VIEWS` (solo importa
   si la acción va a hacer algo, y es lo único que se arregla fuera de la petición).

### Modelo de datos

```sql
create table view_owners (
    view_id   text not null references views (id) on delete cascade,
    owner     text not null,
    joined_at timestamptz not null default now(),
    primary key (view_id, owner)
);

insert into view_owners (view_id, owner) select id, owner from views;

alter table views drop column owner;
```

- La consulta de "mis views" (`getOwnViews`) pasa a hacer join con `view_owners`.
- El conteo para el límite (`ensureMaxNumberOfViews`) cuenta filas de `view_owners` del usuario en ese juego.
- `wow_guilds` sigue con la clave `(blizzard_id, game, mode)` de la solución interina.

### Contrato de la API

| Endpoint | Hoy (interino) | Con la propuesta |
|---|---|---|
| `POST /api/views` de un grupo que ya tiene view | `409 GUILD_ALREADY_TRACKED` (`detail` = viewId) | Añade al usuario como owner. Devuelve la misma forma `Operation` que al crear, con `resourceId` = id de la view existente. Si ya era owner, `409 ALREADY_VIEW_OWNER` (`detail` = viewId). |
| `POST /api/views` de un grupo nuevo | Crea la view | Igual, con el `name` de la petición. |
| `DELETE /api/views/{id}` de una view de grupo, por un owner | Borra la view | Quita al usuario de los owners. Si era el último, borra la view como hoy. |
| `DELETE /api/views/{id}` con `deleteAnyView` (admin) | Borra la view | Borra la view aunque tenga owners. |
| `PUT /api/views/{id}` de una view de grupo, o `PATCH` con `name` o `entities` | Cambia la view | `400 GUILD_VIEW_NOT_EDITABLE`, también con `editAnyView` |
| Respuestas de views (`SimpleView`, listas, detalle) | `owner: "x"` | `owners: ["x", "y"]` |
| `POST /api/entities/groups/exists` | `{ group, viewId }` (en Classic, `mode` obligatorio) | Igual. El frontend lo usa para ofrecer "Unirme". |
| `POST /api/entities/exists/guild` (deprecated) | `{ guild, viewId }` | Igual mientras exista. Se elimina cuando los frontends usen `/entities/groups/exists`. |

Las comprobaciones de permisos que hoy hacen `maybeView.owner == client` (`ViewsController`: ver, editar y borrar
la propia view) pasan a hacer `client in maybeView.owners`.

### Unirse sin endpoint nuevo

Unirse reutiliza `POST /api/views`, sin un endpoint de join por `viewId`. Es una rama de la lógica actual: donde hoy
`ViewsService` lanza `GuildAlreadyTracked(viewId)`, pasa a añadir al usuario como owner de esa view. La búsqueda por
grupo (y modo, en Classic) no cambia. Si dos usuarios crean la misma guild a la vez, el segundo se une en vez de
recibir un 409.

Al implementar esa rama:

1. **Guarda `VIEW_OWNER_JOINED`, no `VIEW_CREATED`.** La respuesta es la misma `Operation` en los dos casos (el
   frontend ya sabe por `/entities/groups/exists` si crea o se une), así que el evento es lo único que distingue
   crear de unirse para la operación y su procesador.
2. **Comprueba el límite antes de unirse.** `ensureMaxNumberOfViews` también se aplica en la rama de unirse
   (decisión 2), después de comprobar que no es ya owner (decisión 6); si no, unirse sería una forma de saltarse el
   límite de views.

### Eventos

- Nuevos, en pares comando → hecho como el resto de eventos de views, con aggregate `/views/{id}` y payload
  `(id, owner)`, donde `owner` es quien se une o se va:
  - `VIEW_OWNER_TO_BE_JOINED` → `VIEW_OWNER_JOINED`.
  - `VIEW_OWNER_TO_BE_LEFT` → `VIEW_OWNER_LEFT`, o `VIEW_DELETED` si se iba el último owner.
- `VIEW_OWNER_JOINED` y `VIEW_OWNER_LEFT` completan la operación (`OperationsService`), porque unirse y salir no
  sincronizan nada.
- El campo `owner` de `Event` sigue siendo quien hace la acción; no cambia.
- `VIEW_TO_BE_DELETED` y `VIEW_DELETED` sustituyen `owner` por `owners`: la lista de owners de la view al borrarla, para
  ver en el visor de operaciones quién se quedó sin ella. Los eventos guardados antes se leen con `owners` vacío.
- **Salir y borrar van en la misma transacción.** Al procesar `VIEW_OWNER_TO_BE_LEFT`, se quita al owner y, si no
  quedan owners, se borra la view (con el mismo efecto que `VIEW_DELETED`). Si se hace en dos pasos, alguien que se une
  justo cuando el último se va puede quedar en una view borrada.
- Unirse a una view que se ha borrado entre la petición y el procesado hace fallar la operación.

### Frontends (todos usan `owner` hoy)

- **alcaland-ranks** (retail, Classic, Forever, LoL; o7gg se fusionó en él): usar `owners`. En el formulario de view
  de grupo:
  - Si `/entities/groups/exists` devuelve `viewId`, ofrecer "Unirme" en vez de "Crear". En Classic, enviar el `mode`
    de la view: cada modo tiene su propia view.
  - Ocultar el campo nombre al unirse.
  - En una view de grupo, el botón de borrar pasa a ser "Salir", y no hay botón de editar.
  - `409 ALREADY_VIEW_OWNER`: llevar a la view de `detail`.
- **osborno-gestiones** (backoffice): usar `owners` (lista o contador). El borrado de admin sigue borrando la view
  entera. Para destacar una view de grupo, `PATCH` solo con `featured`: un `PUT` falla.

### Plan de entrega

Seguir el proceso habitual de features (backend + apimock en una PR, frontends en las suyas):

1. Cerrar el contrato con esta tabla y confirmar la decisión 4.
2. Backend: migración `view_owners`, permisos por `owners`, unirse y salir con sus eventos, views de grupo no editables
   y respuestas con `owners`. Apimock: el mismo contrato y `npm run sync-roles` si cambian actividades.
3. Frontends: los dos, porque el cambio de `owner` a `owners` rompe a ambos.
4. Desplegar la rama del backend en Fly y probar en el preview de Netlify antes de mergear. **La migración borra
   `views.owner`, así que no se puede deshacer redesplegando:** mergear y desplegar los frontends justo después del
   backend.

## Followers (feature futura)

Owners y followers son conceptos distintos, y una view puede tener n de cada uno:

- **Owners:** pueden editar la view y la mantienen viva. Sirve para compartir la edición de una view normal (sanxei da
  permisos a Éric) y es lo que pasa al unirse a una view de grupo. Si se va un owner, la view sigue con los demás.
- **Followers:** solo la ven, por ejemplo en su landing. No la editan ni deciden si sigue existiendo.

Implementarlo después de esta propuesta, sin tocar `view_owners`:

- Tabla propia `view_followers`. "Views que sigo" es una consulta aparte de "mis views" (`getOwnViews`).
- Cada usuario tiene un presupuesto de views que puede seguir, separado del límite de views de las que es owner. Iría en
  el rol, igual que `maxNumberOfViews` (por ejemplo `maxNumberOfFollowedViews`).

**Pregunta abierta: qué pasa con los followers cuando se va el último owner.**

1. La view se borra y los followers la pierden. Es lo más simple y lo que hace esta propuesta.
2. El follower más antiguo pasa a ser owner. La view sobrevive, pero alguien recibe permisos que no ha pedido.
3. El último owner no puede irse mientras haya followers; antes tiene que pasar la propiedad a otro.

Para las views de grupo basta la 1, porque cualquiera la recrea y se une. Para las views normales se decide al
implementar followers.

## Temas relacionados pendientes

- **Caché de entidades borradas (verificado, no es un bug):** al borrar una view, `EntitiesEventProcessor` borra las
  entidades que ya no están en ninguna view, pero no su caché (`EntitiesController.deleteEntity` sí la borra), y
  `data_cache` no tiene clave foránea hacia `entities`. Aun así es inofensivo: los ids salen de la secuencia
  `entities_ids` y no se reutilizan, y `CacheGameDataRunnable` borra los registros de más de 24 h. Solo convendría
  unificarlo por coherencia.
- **Casts en resolvers:** `GroupSource` no lleva el tipo del grupo y `WowClassicGuildUpdater` hace un cast (hay un
  TODO). Los resolvers también convierten `EntityRequest` al tipo de su juego. No bloquea esta propuesta.
- **Tabla genérica de grupos** (fase 3 del refactor `Guild` → `Group`): cuando se integre otro juego con grupos
  (chess), sustituir `wow_guilds` por una tabla genérica y `isGuild` por `isGroup`. Conviene hacerlo junto con esta
  propuesta, o después, para tocar el contrato una sola vez.
