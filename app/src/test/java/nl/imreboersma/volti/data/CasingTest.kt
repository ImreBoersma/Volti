package nl.imreboersma.volti.data

import org.junit.Assert.assertEquals
import org.junit.Test

class CasingTest {
    @Test
    fun aTitleInCapitalsGetsTitleCase() {
        assertEquals("Danse Macabre", ocrCase("DANSE MACABRE"))
        assertEquals("La Danse des Canards", ocrCase("LA DANSE DES CANARDS"))
        assertEquals("Symphony No. 5 in C Minor", ocrCase("SYMPHONY NO. 5 IN C MINOR"))
        assertEquals("Concerto in E Minor", ocrCase("CONCERTO IN E MINOR"))
        assertEquals("March in Bb", ocrCase("MARCH IN Bb"))
        assertEquals("1st Suite in Eb", ocrCase("1ST SUITE IN EB"))
        assertEquals("Suite IV, Allegro", ocrCase("SUITE IV, ALLEGRO"))
        assertEquals("Mix", ocrCase("MIX"))
        assertEquals("Prelude BWV846", ocrCase("PRELUDE BWV846"))
        assertEquals("I'm in the Mood for Love", ocrCase("I'M IN THE MOOD FOR LOVE"))
        assertEquals("L'Arlésienne", ocrCase("L'ARLÉSIENNE"))
        assertEquals("L’Arlésienne", ocrCase("L’ARLÉSIENNE"))
        assertEquals("Prélude à l'Après-Midi d'un Faune", ocrCase("PRÉLUDE À L'APRÈS-MIDI D'UN FAUNE"))
        assertEquals("Star Wars - The Force Awakens", ocrCase("STAR WARS - THE FORCE AWAKENS"))
        assertEquals("Aan de IJssel", ocrCase("aan de ijssel"))
    }

    @Test
    fun aNameInCapitalsGetsTheCaseOfAName() {
        assertEquals("Ludwig van Beethoven", ocrCase("LUDWIG VAN BEETHOVEN"))
        assertEquals("J.S. Bach", ocrCase("J.S. BACH"))
        assertEquals("Nikolai Rimsky-Korsakov", ocrCase("NIKOLAI RIMSKY-KORSAKOV"))
        assertEquals("Paul O'Brien", ocrCase("PAUL O'BRIEN"))
        assertEquals("André de Haske", ocrCase("andré de haske"))
    }

    @Test
    fun mixedCaseStays() {
        assertEquals("John McCartney", ocrCase("John McCartney"))
        assertEquals("Danse macabre", ocrCase("Danse macabre"))
    }
}
