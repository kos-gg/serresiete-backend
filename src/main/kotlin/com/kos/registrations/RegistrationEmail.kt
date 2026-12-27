package com.kos.registrations

import com.kos.emails.Email

fun registrationEmail(to: String, link: String): Email = Email(
    to = to,
    subject = "Tu cuenta de Alcaland está lista para crearse",
    body = """
        |Hola:
        |
        |Hemos aprobado tu cuenta de Alcaland. Elige tu usuario y tu contraseña aquí:
        |
        |$link
        |
        |El enlace caduca en 7 días y solo sirve una vez.
        |Si no has pedido una cuenta, ignora este correo.
    """.trimMargin()
)
