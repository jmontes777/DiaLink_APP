package com.example.dialinkapp

import com.example.dialinkapp.data.ASSISTANT_NOTICE
import com.example.dialinkapp.data.AssistantCategory
import com.example.dialinkapp.data.EMERGENCY_NOTICE
import com.example.dialinkapp.data.assistantQuestions
import com.example.dialinkapp.data.findGuide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantQuestionTest {
    @Test
    fun catalogHasEightCategoriesAndSeventeenUniqueQuestions() {
        assertEquals(8, AssistantCategory.entries.size)
        assertEquals(17, assistantQuestions.size)
        assertEquals(17, assistantQuestions.map { it.id }.toSet().size)
        AssistantCategory.entries.forEach { category ->
            assertTrue(category.title.isNotBlank())
            assertTrue(assistantQuestions.any { it.category == category })
        }
        assistantQuestions.forEach {
            assertTrue(it.id.isNotBlank() && it.question.isNotBlank() && it.answer.isNotBlank())
        }
    }

    @Test
    fun onlyApprovedPatientDestinationsAreUsed() {
        val routes = mapOf(
            "findGuides" to "Guide", "recordVitals" to "RecordVitalSigns", "recordExchange" to "RecordLiquid",
            "viewTrends" to "History", "reviewMeaning" to "History", "viewPrescription" to "Prescription",
            "appointmentDetails" to "appointments", "findNotices" to "Notifications",
            "handHygiene" to "GuideDetail/catheter-care", "exitSiteCare" to "GuideDetail/catheter-care"
        )
        val incidents = listOf("cloudyFluid", "unclearFluid", "hospitalSigns", "blockedFlow",
            "slowFlow", "urgentSymptoms", "contactTeam")
        assertEquals(routes + incidents.associateWith { "GuideDetail/incidents" },
            assistantQuestions.associate { it.id to it.destination })
        assistantQuestions.mapNotNull { it.destination }.filter { it.startsWith("GuideDetail/") }.forEach {
            assertNotNull(it, findGuide(it.substringAfter('/')))
        }
    }

    @Test
    fun noticesExplainTheLimitsOfTheAssistant() {
        assertTrue(ASSISTANT_NOTICE.contains("Ningún profesional atiende esta conversación"))
        assertTrue(ASSISTANT_NOTICE.contains("no se envían a enfermería"))
        assertTrue(ASSISTANT_NOTICE.contains("no las sustituye"))
        assertTrue(EMERGENCY_NOTICE.contains("no avisa a tu equipo ni atiende urgencias"))
        assertTrue(EMERGENCY_NOTICE.contains("Registrar un dato no es pedir ayuda"))
        assertTrue(EMERGENCY_NOTICE.contains("acude a Urgencias o llama al 112 sin esperar respuesta"))
    }

    @Test
    fun cloudyFluidMustNotWaitForAPhoneCall() {
        assertEquals("Acude al hospital sin demora. No esperes a que te atiendan por teléfono. Lleva la bolsa drenada.",
            answer("cloudyFluid"))
        assertTrue(answer("unclearFluid").startsWith("Contacta de inmediato con tu unidad o acude a Urgencias"))
        assertTrue(answer("unclearFluid").contains("sin esperar atención telefónica"))
    }

    @Test
    fun flowProblemsAndOtherWarningsKeepTheirPriority() {
        assertEquals("Acude al hospital sin demora. No intentes resolverlo por tu cuenta.", answer("blockedFlow"))
        assertTrue(answer("slowFlow").contains("llama a tu unidad para consultar"))
        assertTrue(answer("slowFlow").contains("Si no entra o no sale, acude al hospital sin demora"))
        listOf("Acude al hospital sin demora", "rojo intenso u oscuro", "desconectan", "pierden líquido",
            "manguito").forEach { assertTrue(it, answer("hospitalSigns").contains(it)) }
        for (id in listOf("urgentSymptoms", "exitSiteCare")) {
            assertTrue(answer(id).contains("contacta de inmediato con tu unidad o acude a Urgencias", ignoreCase = true))
        }
    }

    private fun answer(id: String) = assistantQuestions.single { it.id == id }.answer
}
