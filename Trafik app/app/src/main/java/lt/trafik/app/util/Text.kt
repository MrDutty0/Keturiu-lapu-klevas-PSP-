package lt.trafik.app.util

import java.text.Normalizer

private val marks = Regex("\\p{Mn}+")

/** "Žirmūnų" -> "zirmunu". Lets "zirm" match Lithuanian names (M-2, spec 4.3.4). */
fun String.normalized(): String = Normalizer.normalize(this, Normalizer.Form.NFD).replace(marks, "").lowercase()
