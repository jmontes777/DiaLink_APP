package com.example.dialinkapp.data

import androidx.annotation.DrawableRes
import com.example.dialinkapp.R

// Apartado de una guía: un título y varias ideas breves.
data class GuideSection(val title: String, val points: List<String>)

// Material externo. Solo se enlaza: no se copia ni se guarda en la aplicación.
data class GuideResource(
    val title: String,
    val source: String,
    val url: String,
    val isVideo: Boolean = false
)

data class Guide(
    val id: String,
    val title: String,
    val summary: String,
    @param:DrawableRes val image: Int,
    val imageDescription: String,
    val sections: List<GuideSection>,
    val resources: List<GuideResource>,
    val warning: String? = null
)

private const val RIOJA_SALUD = "Rioja Salud · Escuela de Pacientes"
private const val NIDDK = "NIDDK · Institutos Nacionales de la Salud de EE. UU."
private const val RIOJA_URL =
    "https://escuelapacientes.riojasalud.es/erc/educacion-pacientes/dialisis-peritoneal"
private const val NIDDK_URL = "https://www.niddk.nih.gov/health-information/informacion-de-la-salud/" +
    "enfermedades-rinones/insuficiencia-renal/dialisis-peritoneal"

private val niddkDialysis = GuideResource("Diálisis peritoneal", NIDDK, NIDDK_URL)
private val niddkFood = GuideResource(
    "Alimentación y nutrición para la diálisis peritoneal", NIDDK, "$NIDDK_URL/alimentacion-nutricion"
)
private val riojaBaxter = GuideResource(
    "Instrucciones del cambio de bolsa Baxter", RIOJA_SALUD, "$RIOJA_URL/81-instrucciones-cambio-bolsa-baxter"
)
private val riojaHands = GuideResource(
    "Técnica del lavado de manos", RIOJA_SALUD, "$RIOJA_URL/78-tecnica-lavado-manos"
)
private val riojaCatheter = GuideResource(
    "Cuidados diarios del orificio de salida", RIOJA_SALUD,
    "$RIOJA_URL/76-cuidados-orificio-salida-cateter-peritoneal"
)
private val riojaHabits = GuideResource(
    "Hábitos de vida en diálisis peritoneal", RIOJA_SALUD, "$RIOJA_URL/74-habitos-vida-dialisis-peritoneal"
)
private val riojaIncidents = GuideResource(
    "Posibles incidencias durante la diálisis peritoneal", RIOJA_SALUD,
    "$RIOJA_URL/84-incidencias-soluciones-dialisis-peritoneal"
)
private val bellvitgeGuide = GuideResource(
    "Diálisis peritoneal: información para pacientes (PDF)", "Hospital Universitari de Bellvitge",
    "https://bellvitgehospital.cat/sites/default/files/inline-files/ifg-dialisi-peritoneal-cast_0.pdf"
)
private val emergencyPhone = GuideResource(
    "Teléfono único de emergencias 112", "Junta de Andalucía · Emergencias 112",
    "https://www.juntadeandalucia.es/organismos/ema/areas/emergencias-112/cecem-112-andalucia.html"
)
private val baxterVideo = GuideResource(
    "Diálisis peritoneal manual con el sistema Baxter", "Rioja Salud · YouTube",
    "https://www.youtube.com/watch?v=wApGWLJOjbU", isVideo = true
)

// Contenido fijo del MVP. Los textos son resúmenes propios de las fuentes enlazadas en cada guía.
val patientGuides = listOf(
    Guide(
        id = "home-dialysis",
        title = "Diálisis peritoneal en casa",
        summary = "Qué es, cómo es un intercambio y cómo prepararte.",
        image = R.drawable.img_guide_dialysis,
        imageDescription = "Bolsa de líquido de diálisis unida por una línea al catéter del abdomen",
        sections = listOf(
            GuideSection("Qué es", listOf(
                "El peritoneo es una membrana que recubre el interior del abdomen. En esta diálisis actúa como filtro.",
                "El líquido de diálisis entra por el catéter, recoge toxinas y exceso de líquido y después se drena.",
                "Puede hacerse a mano, con varios intercambios al día, o con una máquina llamada cicladora, normalmente por la noche."
            )),
            GuideSection("Fases de un intercambio", listOf(
                "Drenaje: sale el líquido que estaba en el abdomen.",
                "Infusión: entra el líquido nuevo.",
                "Permanencia: el líquido se queda en el abdomen el tiempo que indica tu pauta.",
                "Es un resumen. Tu sistema puede tener pasos intermedios."
            )),
            GuideSection("Preparación general", listOf(
                "Elige un lugar limpio, seco y bien iluminado. Cierra puertas y ventanas.",
                "Prepara todo el material y comprueba la caducidad, la concentración y el estado de la bolsa.",
                "La higiene de manos y la mascarilla ayudan a prevenir infecciones. Con el sistema Baxter, por ejemplo, " +
                    "las manos se desinfectan otra vez después de ponerse la mascarilla.",
                "El orden exacto depende de tu sistema. Sigue siempre el que aprendiste en tu entrenamiento " +
                    "y, si dudas, pregunta a tu unidad."
            )),
            GuideSection("Al terminar", listOf(
                "Observa el aspecto del líquido drenado. Si sale turbio, acude al hospital sin demora con la bolsa.",
                "Anota el intercambio en «Registrar líquido»."
            ))
        ),
        resources = listOf(baxterVideo, riojaBaxter, niddkDialysis)
    ),
    Guide(
        id = "catheter-care",
        title = "Higiene y cuidado del catéter",
        summary = "Lavado de manos, cuidado del orificio y ducha.",
        image = R.drawable.img_guide_catheter,
        imageDescription = "Abdomen con el catéter protegido por un apósito y símbolo de higiene",
        sections = listOf(
            GuideSection("Manos limpias", listOf(
                "Lávate las manos siempre antes de tocar el catéter, las conexiones o la bolsa.",
                "Frota palmas, dedos, uñas y muñecas. Sécate con una toalla desechable.",
                "Lleva las uñas cortas."
            )),
            GuideSection("Cuidado diario del orificio", listOf(
                "Revisa y limpia el orificio como te ha enseñado tu equipo, con los productos que te haya indicado.",
                "Sécalo con una gasa estéril, sin frotar, y mantenlo tapado.",
                "Sujeta el prolongador para evitar tirones."
            )),
            GuideSection("Si te acaban de colocar el catéter", listOf(
                "Pregunta a tu unidad cuándo puedes ducharte y quién debe hacer la cura.",
                "No uses objetos cortantes cerca del catéter.",
                "Llama a tu unidad si el apósito se moja, se mancha o se despega."
            )),
            GuideSection("Ducha y baño", listOf(
                "En la ducha, no dirijas el chorro al orificio ni frotes la zona con esponjas. Haz la cura después.",
                "Rioja Salud aconseja evitar la bañera, las piscinas, los lagos y los estanques.",
                "Antes de bañarte en el mar, pregunta a tu unidad si puedes y cómo proteger el catéter."
            ))
        ),
        resources = listOf(riojaCatheter, riojaHands, riojaHabits, bellvitgeGuide),
        warning = "Contacta de inmediato con tu unidad o acude a Urgencias si el orificio está rojo, hinchado, " +
            "duele, sangra o supura. Si el catéter se desconecta o pierde líquido, acude al hospital sin demora."
    ),
    Guide(
        id = "healthy-habits",
        title = "Alimentación y hábitos saludables",
        summary = "Comida, líquidos, actividad física y medicación.",
        image = R.drawable.img_guide_habits,
        imageDescription = "Plato con distintos grupos de alimentos y persona caminando",
        sections = listOf(
            GuideSection("Tu alimentación es personal", listOf(
                "Las cantidades dependen de tus análisis y de tu tratamiento. Acuérdalas con tu equipo o dietista.",
                "Proteínas: tus necesidades pueden cambiar con la diálisis. Consúltalas con tu equipo.",
                "Potasio: acuerda con tu equipo qué cantidad necesitas.",
                "Fósforo: los alimentos procesados suelen llevar aditivos. Busca «fos» en los ingredientes."
            )),
            GuideSection("Sal, líquidos y azúcar", listOf(
                "La sal da sed. Cocina en casa y elige productos bajos en sodio.",
                "Pregunta a tu dietista por mezclas de especias sin sodio ni potasio.",
                "La sopa, la gelatina y el helado también cuentan como líquido.",
                "El líquido de diálisis puede contener glucosa, que aporta calorías y puede hacerte subir de peso."
            )),
            GuideSection("Actividad y vida diaria", listOf(
                "Puedes mantener tu vida laboral, familiar y social.",
                "Caminar es una buena opción. Consulta antes de hacer deporte o esfuerzos que aprieten el abdomen.",
                "Evita el tabaco, el alcohol y otras drogas."
            )),
            GuideSection("Medicación", listOf(
                "Toma la medicación como te la han indicado.",
                "Consulta antes de añadir medicamentos, vitaminas, suplementos o probióticos."
            ))
        ),
        resources = listOf(niddkFood, riojaHabits)
    ),
    Guide(
        id = "incidents",
        title = "Posibles incidencias",
        summary = "Señales de alarma y a quién avisar.",
        image = R.drawable.img_guide_incidents,
        imageDescription = "Bolsa con líquido turbio, señal de aviso y teléfono",
        warning = "DiaLinkApp no avisa a tu equipo ni atiende urgencias. Registrar un dato no es pedir ayuda. " +
            "Si te encuentras muy mal o empeoras rápido, no esperes una respuesta: acude a Urgencias o llama al 112.",
        sections = listOf(
            GuideSection("Acude al hospital sin demora", listOf(
                "El líquido drenado está turbio. No esperes a que te atiendan por teléfono. Lleva la bolsa drenada.",
                "El líquido drenado es rojo intenso u oscuro.",
                "El catéter o la línea se ha desconectado, o se escapa líquido por ellos.",
                "El manguito, la pieza que sujeta el catéter, se ha salido del cuerpo.",
                "No consigues que el líquido entre o salga. No intentes resolverlo por tu cuenta."
            )),
            GuideSection("Contacta de inmediato con tu unidad o acude a Urgencias", listOf(
                "Dudas de si el líquido es transparente o su color te parece raro.",
                "Tienes dolor abdominal, fiebre, escalofríos, náuseas o vómitos.",
                "El orificio está rojo, hinchado, duele, sangra o supura."
            )),
            GuideSection("Llama a tu unidad para consultar", listOf(
                "El líquido entra o sale, pero más despacio de lo habitual.",
                "El líquido drenado es ligeramente rosado. Si aumenta la sangre o no se aclara en 24 horas, acude al hospital.",
                "Has rozado la conexión del prolongador o has olvidado cerrar su llave.",
                "Tienes diarrea o estreñimiento.",
                "Notas hinchazón o un cambio de peso que no esperabas. No cambies las bolsas por tu cuenta.",
                "Notas un bulto nuevo en la ingle o el abdomen."
            )),
            GuideSection("Ten a mano", listOf(
                "El teléfono y el horario de tu unidad de diálisis.",
                "Tus últimos registros, por si te los piden."
            ))
        ),
        resources = listOf(riojaIncidents, riojaCatheter, niddkDialysis, emergencyPhone)
    ),
    Guide(
        id = "resources",
        title = "Vídeos y recursos",
        summary = "Material de fuentes sanitarias para ampliar información.",
        image = R.drawable.img_guide_resources,
        imageDescription = "Libro abierto y pantalla de vídeo",
        sections = listOf(
            GuideSection("Antes de abrirlos", listOf(
                "Se abren fuera de DiaLinkApp y necesitan conexión a Internet.",
                "Si algo no coincide con lo que te han enseñado, sigue a tu equipo.",
                "El vídeo muestra el sistema Baxter como ejemplo. Tu sistema puede ser otro.",
                "No necesitas ver el vídeo para usar las guías: lo esencial está escrito en «Diálisis peritoneal en casa»."
            ))
        ),
        resources = listOf(
            baxterVideo, riojaBaxter, riojaHands, riojaCatheter, riojaHabits, riojaIncidents,
            niddkDialysis, niddkFood, bellvitgeGuide, emergencyPhone
        )
    )
)

fun findGuide(id: String?): Guide? = patientGuides.find { it.id == id }
