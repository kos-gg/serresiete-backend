# Propuesta: ownership compartido de las views de grupo

Estado: **propuesta aplazada** (decidida el 2026-12-05, sin implementar).

## Contexto

Las views de grupo (hoy, guilds de WoW: retail, Classic y Forever; `extraArguments.isGuild: true`) se van a
limitar a **una por grupo y juego**. La solución interina, que se hace antes que esta propuesta, es:

- `POST /api/views` de un guild que ya tiene view → `409 GUILD_ALREADY_TRACKED`, con el id de la view existente en
  `detail`.
- `POST /api/entities/exists/guild` devuelve también `viewId` (o `null`) para avisar antes de crear.
- Las views de grupo son siempre públicas.
- La clave de `wow_guilds` pasa a ser `(blizzard_id, game)`.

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
Es el mismo concepto que los followers, pero usando la noción de owner que ya existe.

### Decisiones tomadas

1. **El nombre de una view de grupo es el del grupo y nadie lo cambia.** El backend lo pone al crearla, a partir del
   grupo resuelto.
2. **Unirse cuenta para el límite de views del usuario** (`maxNumberOfViews` de su rol). Si ya está en el límite, la
   respuesta es `400 TOO_MANY_VIEWS`, igual que al crear.
3. **Los owners viven en una tabla para todas las views**, no solo para las de grupo. Las views normales tienen
   exactamente un owner.
4. **La API sustituye `owner` por `owners`** en las respuestas. Es un cambio que rompe a los clientes, y es a propósito
   para que el modelo quede limpio. *(La respuesta fue "3 owners limpio"; se interpreta como tabla para todas las views
   y `owners` en lugar de `owner`. Confirmarlo antes de empezar.)*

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
- `wow_guilds` sigue con la clave `(blizzard_id, game)` de la solución interina.

### Contrato de la API

| Endpoint | Hoy (interino) | Con la propuesta |
|---|---|---|
| `POST /api/views` de un grupo que ya tiene view | `409 GUILD_ALREADY_TRACKED` (`detail` = viewId) | Añade al usuario como owner. Devuelve la misma forma `Operation` que al crear, con `resourceId` = id de la view existente. Si ya era owner, no hace nada y responde igual. |
| `POST /api/views` de un grupo nuevo | Crea la view | Igual. El `name` de la petición se ignora en views de grupo y se usa el del grupo. |
| `DELETE /api/views/{id}` de una view de grupo, por un owner | Borra la view | Quita al usuario de los owners. Si era el último, borra la view como hoy. |
| `DELETE /api/views/{id}` con `deleteAnyView` (admin) | Borra la view | Borra la view aunque tenga owners. |
| `PUT` / `PATCH /api/views/{id}` de una view de grupo con otro `name` | Cambia el nombre | `400 GUILD_VIEW_NAME_FIXED` |
| Respuestas de views (`SimpleView`, listas, detalle) | `owner: "x"` | `owners: ["x", "y"]` |
| `POST /api/entities/exists/guild` | `{ guild, viewId }` | Igual. El frontend lo usa para ofrecer "Unirme". |

Las comprobaciones de permisos que hoy hacen `maybeView.owner == client` (`ViewsController`: ver, editar y borrar
la propia view) pasan a hacer `client in maybeView.owners`.

### Eventos

- Nuevos: `VIEW_OWNER_JOINED` y `VIEW_OWNER_LEFT`, con aggregate `/views/{id}`. Así unirse y salir se siguen por
  operaciones como el resto de cambios en views.
- El campo `owner` de `Event` sigue siendo quien hace la acción; no cambia.
- **Salir y borrar van en la misma transacción.** Al procesar `VIEW_OWNER_LEFT`, se quita al owner y, si no quedan
  owners, se borra la view (con el mismo efecto que `VIEW_DELETED`). Si se hace en dos pasos, alguien que se une justo
  cuando el último se va puede quedar en una view borrada.

### Frontends (todos usan `owner` hoy)

- **alcaland-ranks** (retail, Forever, LoL): usar `owners`. En el formulario de view de grupo:
  - Si `/entities/exists/guild` devuelve `viewId`, ofrecer "Unirme" en vez de "Crear".
  - Ocultar el campo nombre.
  - En una view de grupo, el botón de borrar pasa a ser "Salir".
- **osborno-gestiones** (backoffice): usar `owners` (lista o contador). El borrado de admin sigue borrando la view
  entera.
- **o7gg** (Classic): usa `owner` en `Home.tsx`; adaptarlo a `owners`.

### Plan de entrega

Seguir el proceso habitual de features (backend + apimock en una PR, frontends en las suyas):

1. Cerrar el contrato con esta tabla y confirmar la decisión 4.
2. Backend: migración `view_owners`, permisos por `owners`, unirse y salir con sus eventos, nombre fijo y respuestas
   con `owners`. Apimock: el mismo contrato y `npm run sync-roles` si cambian actividades.
3. Frontends: los tres, porque el cambio de `owner` a `owners` rompe a todos.
4. Desplegar la rama del backend en Fly y probar en el preview de Netlify antes de mergear. **La migración borra
   `views.owner`, así que no se puede deshacer redesplegando:** mergear y desplegar los frontends justo después del
   backend.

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
