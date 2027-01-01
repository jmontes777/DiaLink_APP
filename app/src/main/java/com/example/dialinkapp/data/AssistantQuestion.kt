package com.example.dialinkapp.data

enum class AssistantCategory(val title: String) {
    INCIDENTS("Incidencias y contacto con el equipo sanitario"),
    APP("Uso de DiaLinkApp"),
    RECORDS("Registro de constantes e intercambios"),
    HISTORY("Historial y evolución"),
    PRESCRIPTION("Prescripción de diálisis"),
    APPOINTMENTS("Citas hospitalarias"),
    NOTICES("Avisos y notificaciones"),
    CARE("Cuidados y recomendaciones de diálisis peritoneal")
}

data class AssistantQuestion(
    val id: String,
    val category: AssistantCategory,
    val question: String,
    val answer: String,
    val destination: String? = null
)

const val ASSISTANT_NOTICE =
    "Elige una pregunta para ver una respuesta preparada. Ningún profesional atiende esta conversación. " +
        "Tus preguntas no se envían a enfermería. Sigue siempre las indicaciones de tu equipo sanitario. " +
        "Este asistente no las sustituye."

const val EMERGENCY_NOTICE =
    "DiaLinkApp no avisa a tu equipo ni atiende urgencias. Registrar un dato no es pedir ayuda. " +
        "Si te encuentras muy mal o empeoras rápido, acude a Urgencias o llama al 112 sin esperar respuesta."

// Fuentes de las guías (T-20.1): I y C, incidencias y orificio de Rioja Salud. D, NIDDK.
// El aviso de urgencias recoge también el 112 de la Junta de Andalucía.
val assistantQuestions = listOf(
    // M-03
    AssistantQuestion(
        "findGuides", AssistantCategory.APP,
        "¿Cómo consulto las guías educativas?",
        "Abre «Guías», elige un tema y desplázate para leer sus apartados. Los enlaces del final se abren " +
            "fuera de DiaLinkApp.",
        "Guide"
    ),
    // M-02
    AssistantQuestion(
        "recordVitals", AssistantCategory.RECORDS,
        "¿Cómo registro mis constantes?",
        "En «Registrar constantes», indica el día y la hora de la medición en horario de Madrid. Completa " +
            "los datos y guarda. Se abrirá el registro de líquidos para esa medición.",
        "RecordVitalSigns"
    ),
    // M-02, T-18.5.1
    AssistantQuestion(
        "recordExchange", AssistantCategory.RECORDS,
        "¿Cómo registro un intercambio si ya guardé las constantes?",
        "En «Registrar líquido», elige el día y la medición. Indica la fecha y hora de inicio y de fin, " +
            "aunque sean días distintos. Completa la toma y guarda.",
        "RecordLiquid"
    ),
    // History.kt
    AssistantQuestion(
        "viewTrends", AssistantCategory.HISTORY,
        "¿Dónde veo mis gráficas?",
        "Abre «Historial» y elige «Evolución». Para consultar una medición y sus intercambios, vuelve a " +
            "«Registros» y abre esa medición.",
        "History"
    ),
    // Tarea 11, History.kt
    AssistantQuestion(
        "reviewMeaning", AssistantCategory.HISTORY,
        "¿Qué significa «Revisado por enfermería»?",
        "Enfermería ha revisado ese registro. No significa que los valores sean normales. Las constantes y " +
            "cada intercambio se revisan por separado.",
        "History"
    ),
    // T-18.4, M-03
    AssistantQuestion(
        "viewPrescription", AssistantCategory.PRESCRIPTION,
        "¿Dónde consulto mi pauta actual?",
        "En Inicio, abre «Ver prescripción». Pulsa «Actualizar» para consultar de nuevo la pauta vigente. " +
            "Si tienes dudas sobre tu tratamiento, consulta a tu equipo por los medios habituales.",
        "Prescription"
    ),
    // T-19.5.2, PatientAppointments.kt
    AssistantQuestion(
        "appointmentDetails", AssistantCategory.APPOINTMENTS,
        "¿Cómo confirmo la fecha de mi próxima cita?",
        "En Inicio, la tarjeta «Próxima cita» muestra la fecha y la hora. Pulsa «Ver mis citas» para consultar " +
            "el lugar y los detalles. Desde la aplicación no puedes cambiar ni cancelar una cita. Para eso, " +
            "contacta con tu centro por los medios habituales.",
        "appointments"
    ),
    // T-18.5.5, T-19.6
    AssistantQuestion(
        "findNotices", AssistantCategory.NOTICES,
        "¿Dónde veo los avisos pendientes?",
        "Pulsa la campana de Inicio y activa «Solo pendientes». Allí puedes consultar avisos de pauta y de " +
            "citas.",
        "Notifications"
    ),
    // C, D
    AssistantQuestion(
        "handHygiene", AssistantCategory.CARE,
        "¿Cuándo debo lavarme las manos?",
        "Lávate las manos antes de tocar el catéter, las conexiones o la bolsa. Sigue la técnica que te " +
            "enseñó tu equipo.",
        "GuideDetail/catheter-care"
    ),
    // C, D, I
    AssistantQuestion(
        "exitSiteCare", AssistantCategory.CARE,
        "¿Cómo cuido el orificio del catéter?",
        "Revisa y limpia el orificio como te enseñó tu equipo, con los productos que te indicó. Si está " +
            "rojo, hinchado, duele, sangra o supura, contacta de inmediato con tu unidad o acude a Urgencias.",
        "GuideDetail/catheter-care"
    ),
    // I
    AssistantQuestion(
        "cloudyFluid", AssistantCategory.INCIDENTS,
        "¿Qué hago si el líquido drenado está turbio?",
        "Acude al hospital sin demora. No esperes a que te atiendan por teléfono. Lleva la bolsa drenada.",
        "GuideDetail/incidents"
    ),
    // I
    AssistantQuestion(
        "unclearFluid", AssistantCategory.INCIDENTS,
        "¿Y si dudo de la transparencia o el color me parece raro?",
        "Contacta de inmediato con tu unidad o acude a Urgencias. Si el líquido está turbio, acude al " +
            "hospital sin demora con la bolsa drenada, sin esperar atención telefónica.",
        "GuideDetail/incidents"
    ),
    // I
    AssistantQuestion(
        "hospitalSigns", AssistantCategory.INCIDENTS,
        "¿En qué otros casos debo ir al hospital sin demora?",
        "Acude al hospital sin demora si el líquido es rojo intenso u oscuro, si el catéter o la línea se " +
            "desconectan o pierden líquido, o si sale del cuerpo el manguito que sujeta el catéter.",
        "GuideDetail/incidents"
    ),
    // I
    AssistantQuestion(
        "blockedFlow", AssistantCategory.INCIDENTS,
        "¿Qué hago si no consigo que el líquido entre o salga?",
        "Acude al hospital sin demora. No intentes resolverlo por tu cuenta.",
        "GuideDetail/incidents"
    ),
    // I
    AssistantQuestion(
        "slowFlow", AssistantCategory.INCIDENTS,
        "¿Y si el líquido entra o sale más despacio de lo habitual?",
        "Si el líquido circula más despacio, llama a tu unidad para consultar. Si no entra o no sale, acude " +
            "al hospital sin demora. No intentes resolverlo por tu cuenta.",
        "GuideDetail/incidents"
    ),
    // I, D
    AssistantQuestion(
        "urgentSymptoms", AssistantCategory.INCIDENTS,
        "¿Qué hago si tengo dolor abdominal, fiebre, escalofríos, náuseas o vómitos?",
        "Contacta de inmediato con tu unidad o acude a Urgencias.",
        "GuideDetail/incidents"
    ),
    // I, M-03.1
    AssistantQuestion(
        "contactTeam", AssistantCategory.INCIDENTS,
        "¿Cómo hago llegar una consulta a enfermería?",
        "Usa los medios habituales de tu unidad. Ten a mano su teléfono y horario. Aquí nadie recibe tu " +
            "pregunta. Guardar un registro tampoco avisa de una urgencia.",
        "GuideDetail/incidents"
    )
)
