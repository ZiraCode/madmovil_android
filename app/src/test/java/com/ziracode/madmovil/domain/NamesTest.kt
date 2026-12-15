package com.ziracode.madmovil.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class NamesTest {

    @Test
    fun capitalsBecomeTitleCaseWithSmallWords() {
        assertEquals("Barrio de la Paz", Names.tidy("BARRIO DE LA PAZ"))
        assertEquals("Las Tablas", Names.tidy("LAS TABLAS"))
        assertEquals("Hospital 12 de Octubre", Names.tidy("HOSPITAL 12 DE OCTUBRE"))
    }

    @Test
    fun accentsHyphensAndInitials() {
        assertEquals("Alcalá-Meco", Names.tidy("ALCALÁ-MECO"))
        assertEquals("C.C. la Gavia", Names.tidy("C.C. LA GAVIA"))
        assertEquals("Pza. de Castilla", Names.tidy("PZA. DE CASTILLA"))
        assertEquals("Villaverde Alto (C/Real)", Names.tidy("VILLAVERDE ALTO (C/REAL)"))
        assertEquals("Carlos III", Names.tidy("CARLOS III"))
        assertEquals("Ctra.A2-Col.Fin de Semana", Names.tidy("CTRA.A2-COL.FIN DE SEMANA"))
    }

    @Test
    fun mixedCaseAndNumbersAreLeftAlone() {
        assertEquals("Pinar de Chamartín", Names.tidy("Pinar de Chamartín"))
        assertEquals("METRO Sol", Names.tidy("METRO Sol"))
        assertEquals("IFEMA Norte", Names.tidy("IFEMA Norte"))
        assertEquals("123", Names.tidy("123"))
        assertEquals("La Elipa", Names.tidy("LA ELIPA"))
    }

    @Test
    fun longCapitalWordsInMixedTextAreTidied() {
        assertEquals("Madrid (Av. de América)", Names.tidy("MADRID (Av. de América)"))
        assertEquals("Alcobendas-Hospital Infanta Sofía", Names.tidy("ALCOBENDAS-Hospital Infanta Sofía"))
        assertEquals("Atocha EMT", Names.tidy("Atocha EMT"))
    }
}
