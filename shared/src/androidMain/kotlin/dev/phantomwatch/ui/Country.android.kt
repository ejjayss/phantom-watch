package dev.phantomwatch.ui

import android.content.res.Resources
import android.telephony.TelephonyManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

@Composable
actual fun deviceCountry(): Country {
    Geo.overrideCode.takeIf { it.length == 2 }?.let { code ->
        return Country(code, displayName(code))
    }
    val tm = LocalContext.current.getSystemService(TelephonyManager::class.java)
    // a roaming or unprovisioned sim reports no country, but the carrier id still names it
    val code = sequenceOf(
        tm?.networkCountryIso,
        tm?.simCountryIso,
        tm?.simOperator?.takeIf { it.length >= 5 }?.let { it.substring(0, 3) }
            ?.toIntOrNull()?.let { mcc -> McCountry[mcc] },
        Resources.getSystem().configuration.locales[0].country,
    ).mapNotNull { it?.uppercase()?.takeIf { c -> c.length == 2 } }.firstOrNull()
        ?: return Country("", "")
    return Country(code, displayName(code))
}

// the article is an english tic, a translated rail would read "top 10 sa the pilipinas"
private fun displayName(code: String): String {
    val locale = Locale.getDefault()
    val name = Locale.Builder().setRegion(code).build().getDisplayCountry(locale).ifBlank { code }
    return if (locale.language == "en") countryName(code, name) else name
}

private val McCountry = mapOf(515 to "PH", 310 to "US", 302 to "CA", 214 to "ES", 262 to "DE", 234 to "GB")

actual fun deviceLanguageTag(): String = Locale.getDefault().toLanguageTag()
