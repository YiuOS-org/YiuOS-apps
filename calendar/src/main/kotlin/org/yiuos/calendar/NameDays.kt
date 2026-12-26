package org.yiuos.calendar

import org.yiuos.shared.Holidays
import java.text.Normalizer
import java.time.LocalDate

/** Greek name days of common names, in Greek and in Latin letters. */
object NameDays {
    /** Month and day, then the names. Names with several days have the one that most people keep. */
    private const val FIXED = """
1/1 Βασίλης Βασίλειος Βασιλική Βάσω Βίκυ Vasilis Vassilis Vasileios Vasiliki Vaso Vicky Vicki Basil
1/6 Φώτης Φώτιος Φωτεινή Ιορδάνης Θεοφάνης Φάνης Φανή Θεοφανία Fotis Fotios Fotini Foteini Iordanis Theofanis Fanis Fani
1/7 Γιάννης Ιωάννης Γιάννα Ιωάννα Giannis Yiannis Yannis Ioannis Gianna Yianna Ioanna John Joanna
1/17 Αντώνης Αντώνιος Αντωνία Τόνια Antonis Antonios Antonia Tonia Anthony
1/18 Θανάσης Αθανάσιος Αθανασία Νάσος Σούλα Thanasis Athanasios Athanasia Nasos
1/20 Ευθύμης Ευθύμιος Ευθυμία Efthimis Efthymis Efthymia Efthimia
1/25 Γρηγόρης Γρηγόριος Μαργαρίτα Grigoris Grigorios Margarita
2/3 Σταμάτης Σταμάτιος Σταματία Συμεών Stamatis Stamatia Symeon
2/10 Χαράλαμπος Μπάμπης Χάρης Χαρά Χαραλαμπία Haralampos Charalampos Babis Bampis Haris Charis Hara Chara
2/17 Θόδωρος Θεόδωρος Θεοδώρα Θοδωρής Δώρα Theodoros Thodoris Theodora Dora Theodore
3/25 Βαγγέλης Ευάγγελος Ευαγγελία Βαγγελιώ Εύα Λίτσα Vangelis Vagelis Evangelos Evangelia Eva Litsa
5/5 Ειρήνη Ρένα Eirini Irini Irene Rena
5/21 Κώστας Κωνσταντίνος Κωνσταντίνα Ντίνα Ελένη Λένα Νανά Kostas Costas Konstantinos Constantinos Konstantina Dina Ntina Eleni Elena Lena Helen Dinos Ντίνος Έλενα
6/29 Πέτρος Παύλος Παυλίνα Πέτρα Petros Pavlos Pavlina Petra Peter Paul
6/30 Απόστολος Τόλης Αποστολία Apostolos Tolis Apostolia
7/7 Κυριακή Κική Kyriaki Kiki
7/17 Μαρίνα Marina
7/20 Ηλίας Λιάκος Ηλιάνα Ilias Elias Iliana
7/22 Μαγδαληνή Μάγδα Λένια Magdalini Magda
7/26 Παρασκευή Βούλα Εύη Βιβή Paraskevi Voula Evi Vivi
7/27 Παντελής Παντελεήμων Pantelis Panteleimon
8/6 Σωτήρης Σωτήριος Σωτηρία Sotiris Sotirios Sotiria
8/15 Μαρία Μαίρη Μάριος Παναγιώτης Παναγιώτα Γιώτα Πάνος Δέσποινα Ντέπη Μάρω Maria Mary Marios Panagiotis Panagiota Giota Yiota Panos Despina Despoina
8/27 Φανούρης Fanouris
8/30 Αλέξανδρος Αλέκος Αλέξης Αλεξάνδρα Alexandros Alekos Alexandra Alexander Alex
9/8 Παναγία
9/14 Σταύρος Σταυρούλα Stavros Stavroula
9/17 Σοφία Αγάπη Ελπίδα Πίστη Sofia Sophia Agapi Elpida Pisti
9/20 Ευστάθιος Στάθης Ευσταθία Efstathios Stathis
10/18 Λουκάς Loukas Luke
10/26 Δημήτρης Δημήτριος Δήμητρα Μίμης Τζίμης Dimitris Dimitrios Dimitra Mimis Demetris Jim
11/8 Μιχάλης Μιχαήλ Άγγελος Αγγελική Γαβριήλ Στρατής Ταξιάρχης Γκέλυ Michalis Mihalis Michail Angelos Aggelos Angeliki Aggeliki Gavriil Stratis Michael
11/13 Χρυσόστομος Chrysostomos
11/14 Φίλιππος Filippos Philip Philippos
11/16 Ματθαίος Matthaios Matthew
11/25 Κατερίνα Αικατερίνη Καίτη Κάτια Katerina Aikaterini Kaiti Katia Catherine
11/26 Στέλιος Στυλιανός Στέλλα Στυλιανή Stelios Stylianos Stella Styliani
11/30 Ανδρέας Αντρέας Ανδριάνα Andreas Andriana Andrew
12/4 Βαρβάρα Varvara Barbara
12/5 Σάββας Σαββούλα Savvas Savas
12/6 Νίκος Νικόλαος Νικολέτα Νίκη Νικόλας Nikos Nikolaos Nikoleta Nikolas Nicholas Nick
12/9 Άννα Anna
12/12 Σπύρος Σπυρίδων Σπυριδούλα Spyros Spiros Spyridon Spyridoula
12/15 Λευτέρης Ελευθέριος Ελευθερία Σίλβια Lefteris Eleftherios Eleftheria
12/17 Διονύσης Διονύσιος Διονυσία Dionysis Dionisis Dionysia
12/18 Σεβαστιανός Sevastianos
12/24 Ευγενία Evgenia Eugenia
12/25 Χρήστος Χριστίνα Χρύσα Χρυσούλα Χρύσανθος Christos Hristos Christina Chrysa Chrysoula Chris
12/26 Μανώλης Εμμανουήλ Μάνος Εμμανουέλα Manolis Manos Emmanouil Emmanouela
12/27 Στέφανος Στεφανία Stefanos Stephanos Stefania Stephen
"""
    /** Days after the Greek Easter. */
    private const val MOVING = """
-8 Λάζαρος Lazaros
-7 Βάιος Βάγια Vaios Vagia
0 Αναστασία Αναστάσιος Τάσος Τασούλα Νατάσα Πασχάλης Λάμπρος Λαμπρινή Anastasia Anastasios Tasos Natasa Natasha Paschalis Lampros Lambros
7 Θωμάς Thomas Θωμαή
"""
    private fun plain(name: String) = Normalizer.normalize(name, Normalizer.Form.NFD).replace(Regex("\\p{Mn}"), "").uppercase().replace('Σ', 'ς').replace('ς', 'Σ')
    private fun lines(text: String) = text.trim().lines().map { it.split(' ') }
    private val fixed by lazy { lines(FIXED).flatMap { line -> val (month, day) = line[0].split('/').map(String::toInt); line.drop(1).map { plain(it) to (month to day) } }.toMap() }
    private val moving by lazy { lines(MOVING).flatMap { line -> line.drop(1).map { plain(it) to line[0].toLong() } }.toMap() }
    private val george = listOf("Γιώργος", "Γεώργιος", "Γεωργία", "Γωγώ", "Giorgos", "Yiorgos", "Yorgos", "Georgios", "Georgia", "Gogo", "George").map(::plain).toSet()
    private val mark = listOf("Μάρκος", "Markos", "Mark").map(::plain).toSet()

    /** The name day of the first name in [name], in [year]. */
    fun on(name: String, year: Int): LocalDate? {
        val first = plain(name.trim().substringBefore(' '))
        if (first.isEmpty()) return null
        val easter = Holidays.orthodoxEaster(year)
        fixed[first]?.let { (month, day) -> return LocalDate.of(year, month, day) }
        moving[first]?.let { return easter.plusDays(it) }
        // Saint George waits until Lent is over.
        if (first in george) return LocalDate.of(year, 4, 23).let { if (it <= easter) easter.plusDays(1) else it }
        if (first in mark) return LocalDate.of(year, 4, 25).let { if (it <= easter) easter.plusDays(2) else it }
        return null
    }
}
