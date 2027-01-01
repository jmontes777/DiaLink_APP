package com.example.dialinkapp

import com.example.dialinkapp.data.findGuide
import com.example.dialinkapp.data.patientGuides
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideTest {
    @Test
    fun everyRequiredTopicIsAvailable() {
        assertEquals(
            listOf("home-dialysis", "catheter-care", "healthy-habits", "incidents", "resources"),
            patientGuides.map { it.id }
        )
    }

    @Test
    fun everyGuideHasContentAndSources() {
        patientGuides.forEach { guide ->
            assertTrue(guide.id, guide.sections.isNotEmpty() && guide.sections.all { it.points.isNotEmpty() })
            assertTrue(guide.id, guide.resources.isNotEmpty() && guide.resources.all { it.source.isNotBlank() })
            // El listado usa la dirección como clave, así que no puede repetirse en una guía.
            assertEquals(guide.id, guide.resources.size, guide.resources.map { it.url }.toSet().size)
        }
    }

    @Test
    fun resourcesOnlyUseReviewedHttpsSites() {
        val sites = listOf(
            "https://escuelapacientes.riojasalud.es/", "https://www.niddk.nih.gov/",
            "https://bellvitgehospital.cat/", "https://www.youtube.com/watch?v=",
            "https://www.juntadeandalucia.es/"
        )
        patientGuides.flatMap { it.resources }.forEach { resource ->
            assertTrue(resource.url, sites.any { resource.url.startsWith(it) })
        }
    }

    @Test
    fun cloudyFluidDoesNotWaitForAPhoneAnswer() {
        val sections = checkNotNull(findGuide("incidents")).sections
        val urgent = sections.first()
        assertEquals("Acude al hospital sin demora", urgent.title)
        assertTrue(urgent.points.any { "turbio" in it && "No esperes" in it })
        // El aspecto dudoso va aparte y el líquido turbio no aparece entre las consultas telefónicas.
        assertTrue(sections[1].points.any { "Dudas" in it })
        assertTrue(sections.drop(1).flatMap { it.points }.none { "turbio" in it })
    }

    @Test
    fun correctedGuidesIncludeTheirSources() {
        val catheter = checkNotNull(findGuide("catheter-care")).resources
        assertTrue(catheter.any { it.url.endsWith("74-habitos-vida-dialisis-peritoneal") })
        val incidents = checkNotNull(findGuide("incidents"))
        assertTrue("112" in incidents.warning.orEmpty())
        assertTrue(incidents.resources.any { "112" in it.title })
    }

    @Test
    fun unknownGuideIsNotFound() {
        assertEquals("incidents", findGuide("incidents")?.id)
        assertNull(findGuide("unknown"))
        assertNull(findGuide(null))
    }
}
