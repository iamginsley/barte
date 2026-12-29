package com.iamginsley.barte.core.model

import java.util.Locale

/** Picks an icon for an expense from words in its title ("Pizza" → fork and knife). */
enum class ExpenseIcon(private vararg val words: String) {
    // German and English words; matched as substrings of the padded, lower-cased title, so short
    // English words carry a leading space (" car" must not match "Oscar"). The first match wins.
    Dog("dackel", "hund", "wuff", "dachshund", " dog", "woof"),
    Food(
        "essen", "pizza", "restaurant", "burger", "sushi", "döner", "kebab", "dinner", "mittag", "frühstück", "brunch", "grill", "pasta",
        "food", "lunch", "breakfast", " meal", "takeaway", "takeout", "fish & chips", "bbq",
    ),
    Drinks("bier", "wein", "drinks", "bar", "cocktail", "spritzer", "prost", "party", "hütte", "beer", "wine", " pub", "cheers"),
    Coffee("kaffee", "café", "cafe", "coffee", "kuchen", "cake"),
    Groceries(
        "einkauf", "supermarkt", "spar", "billa", "hofer", "rewe", "lidl", "aldi", "edeka", "penny", "dm", "lebensmittel",
        "grocer", "supermarket", "shopping", "tesco", "sainsbury", "walmart", "whole foods", "trader joe",
    ),
    Car("taxi", "uber", "bolt", "auto", "maut", "parken", "vignette", "mietwagen", " car ", " car", "cab ", " toll", "parking", "rental car"),
    Ski("ski", "lift", "piste", "slope"),
    Fuel("tank", "sprit", "benzin", "diesel", "laden", "fuel", "petrol", " gas ", "gasoline", "charging"),
    Transit("zug", "bahn", "öbb", "db ", "u-bahn", "tube", "bus", "ticket öffi", "öffi", "train", "metro", "subway", "tram", "rail"),
    Flight("flug", "flight", "ryanair", "easyjet", "lufthansa", "austrian", "plane", "airline"),
    Bed("hotel", "chalet", "airbnb", "unterkunft", "hostel", "apartment", "ferienwohnung", "accommodation", "lodging", "cabin"),
    House("miete", "wohnung", " rent", " flat "),
    Power("strom", "energie", "electricity", "energy", "power bill", "utilities"),
    Internet("internet", "wlan", "wifi", "netflix", "spotify", "abo", "subscription", "broadband"),
    Film("kino", "film", "cinema", "movie"),
    Ticket("ticket", "konzert", "festival", "eintritt", "museum", "concert", "admission", "entry"),
    Gift("geschenk", "geburtstag", "present", "gift", "birthday"),
    Cleaning("putz", "reinigung", "wasch", "cleaning", "laundry", "detergent"),
    Health("apotheke", "arzt", "pharmacy", "doctor", "medicine"),
    Other,
    Settlement;

    companion object {
        fun of(title: String, isSettlement: Boolean = false): ExpenseIcon {
            if (isSettlement) return Settlement
            val text = " " + title.lowercase(Locale.ROOT) + " "
            return entries.firstOrNull { icon -> icon.words.any { it in text } } ?: Other
        }
    }
}
