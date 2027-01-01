"""The fictional world the personas live in.

Every institution, app, merchant and person here is invented. Sender codes,
helplines, VPAs and URLs are fictional too (helplines use the 1800-555 range,
URLs use the reserved .example domain, scam phone numbers start with 55, which
is not an Indian mobile range). Real banks, apps or merchants must never be
added here: the catalogue and fixture tests reject well-known real names.
"""

from __future__ import annotations

# kind: bank | upi_app | wallet | bnpl | lender
ISSUERS: dict[str, dict] = {
    "zenora": {"kind": "bank", "name": "Zenora Bank", "short": "ZENORA", "code": "ZENBNK",
               "helpline": "1800-555-0101", "vpa": "zenora", "web": "zenora.example"},
    "kestrel": {"kind": "bank", "name": "Kestrel Bank", "short": "KESTREL", "code": "KSTRBK",
                "helpline": "1800-555-0102", "vpa": "kestrel", "web": "kestrelbank.example"},
    "amberline": {"kind": "bank", "name": "Amberline Bank", "short": "AMBERLINE", "code": "AMBRBK",
                  "helpline": "1800-555-0103", "vpa": "amber", "web": "amberline.example"},
    "tidewell": {"kind": "bank", "name": "Tidewell Bank", "short": "TIDEWELL", "code": "TIDEBK",
                 "helpline": "1800-555-0104", "vpa": "tidewell", "web": "tidewell.example"},
    "paykite": {"kind": "upi_app", "name": "PayKite", "short": "PAYKITE", "code": "PAYKIT",
                "helpline": "1800-555-0201", "vpa": "paykite", "web": "paykite.example"},
    "tapsy": {"kind": "upi_app", "name": "Tapsy", "short": "TAPSY", "code": "TAPSYP",
              "helpline": "1800-555-0202", "vpa": "tapsy", "web": "tapsy.example"},
    "pocketly": {"kind": "wallet", "name": "Pocketly", "short": "POCKETLY", "code": "PCKTLY",
                 "helpline": "1800-555-0301", "vpa": "pocketly", "web": "pocketly.example"},
    "laterlane": {"kind": "bnpl", "name": "LaterLane", "short": "LATERLANE", "code": "LTRLNE",
                  "helpline": "1800-555-0401", "vpa": "laterlane", "web": "laterlane.example"},
    "greenleaf": {"kind": "lender", "name": "Greenleaf Home Finance", "short": "GREENLEAF", "code": "GRNLHF",
                  "helpline": "1800-555-0501", "vpa": "greenleaf", "web": "greenleaf.example"},
}

# category ids follow PROJECT.md §7 (snake_case).
CATEGORIES = (
    "food_delivery", "groceries", "dining_out", "transport", "fuel", "shopping",
    "bills_utilities", "rent", "emi_loans", "subscriptions", "health", "education",
    "travel", "entertainment", "family_p2p", "cash", "fees_interest", "other",
)

CHANNELS = ("card", "upi", "debit", "upi_lite", "wallet", "bnpl", "cash")

# key -> name (display), category, vpa (UPI id), online (card-not-present, OTP likely),
# returns (purchases can be returned and refunded).
MERCHANTS: dict[str, dict] = {
    "bhookh_express": {"name": "Bhookh Express", "category": "food_delivery", "vpa": "bhookhexpress@kestrel", "online": True},
    "tiffin_trail": {"name": "TiffinTrail", "category": "food_delivery", "vpa": "tiffintrail.pay@zenora", "online": True},
    "quickbasket": {"name": "QuickBasket", "category": "groceries", "vpa": "quickbasket@amber", "online": True, "returns": True},
    "annapurna_kirana": {"name": "Annapurna Kirana Store", "category": "groceries", "vpa": "annapurnakirana@paykite"},
    "daily_mandi": {"name": "Daily Mandi Vegetables", "category": "groceries", "vpa": "dailymandi01@tapsy"},
    "cafe_monsoon": {"name": "Cafe Monsoon", "category": "dining_out", "vpa": "cafemonsoon@kestrel"},
    "udupi_tiffin": {"name": "Udupi Tiffin House", "category": "dining_out", "vpa": "udupitiffin@paykite"},
    "campus_canteen": {"name": "Campus Canteen", "category": "dining_out", "vpa": "campuscanteen@paykite"},
    "chai_tapri": {"name": "Sharma Chai Tapri", "category": "dining_out", "vpa": "sharmachai@paykite"},
    "hostel_mess": {"name": "Annapurna Hostel Mess", "category": "dining_out", "vpa": "annapurnamess@amber"},
    "rideroo": {"name": "RideRoo", "category": "transport", "vpa": "rideroo@kestrel", "online": True},
    "city_metro": {"name": "City Metro Rail", "category": "transport", "vpa": "citymetro@pocketly"},
    "tollway_fastag": {"name": "Tollway FASTag", "category": "transport", "vpa": "tollwayfastag@zenora", "online": True},
    "autocare": {"name": "AutoCare Service Centre", "category": "transport", "vpa": "autocareservice@kestrel"},
    "highway_fuels": {"name": "Highway Fuels", "category": "fuel", "vpa": "highwayfuels@zenora"},
    "sunrise_petro": {"name": "Sunrise Petro", "category": "fuel", "vpa": "sunrisepetro@kestrel"},
    "bazaarly": {"name": "Bazaarly", "category": "shopping", "vpa": "bazaarly@amber", "online": True, "returns": True},
    "trendora": {"name": "Trendora", "category": "shopping", "vpa": "trendora@kestrel", "online": True, "returns": True},
    "city_power": {"name": "City Power Board", "category": "bills_utilities", "vpa": "citypowerboard@zenora", "online": True},
    "netnova": {"name": "NetNova Broadband", "category": "bills_utilities", "vpa": "netnova@kestrel", "online": True},
    "mobitel": {"name": "MobiTel Recharge", "category": "bills_utilities", "vpa": "mobitel@amber", "online": True},
    "streamly": {"name": "Streamly", "category": "subscriptions", "vpa": "streamly@kestrel", "online": True},
    "tunebox": {"name": "TuneBox", "category": "subscriptions", "vpa": "tunebox@zenora", "online": True},
    "clouddesk": {"name": "CloudDesk Pro", "category": "subscriptions", "vpa": "clouddesk@amber", "online": True},
    "skillnest": {"name": "SkillNest", "category": "education", "vpa": "skillnest@tidewell", "online": True},
    "careplus": {"name": "CarePlus Pharmacy", "category": "health", "vpa": "careplus@tidewell"},
    "campus_books": {"name": "Campus Bookstore", "category": "education", "vpa": "campusbooks@amber"},
    "little_oaks": {"name": "Little Oaks School", "category": "education", "vpa": "littleoaks@tidewell", "online": True},
    "railyatra": {"name": "RailYatra", "category": "travel", "vpa": "railyatra@zenora", "online": True},
    "reeltime": {"name": "ReelTime Cinemas", "category": "entertainment", "vpa": "reeltime@tapsy", "online": True},
    "greenleaf_loan": {"name": "Greenleaf Home Finance", "category": "emi_loans", "vpa": "greenleafhf@tidewell"},
    "gas_agency": {"name": "Jyoti Gas Agency", "category": "bills_utilities", "vpa": "jyotigas@kestrel"},
    "skyhop": {"name": "SkyHop Airways", "category": "travel", "vpa": "skyhop@kestrel"},
    # Abroad (generator v1 traveller): paid by card in the merchant's currency. `city` is where the
    # card descriptor says the merchant is; `currency` the only currency it charges in.
    "cafe_azulejo": {"name": "Cafe Azulejo", "category": "dining_out", "city": "LISBON", "currency": "EUR"},
    "mercado_fresco": {"name": "Mercado Fresco", "category": "groceries", "city": "LISBON", "currency": "EUR"},
    "tram_vinte": {"name": "Tram Vinte Transit", "category": "transport", "city": "LISBON", "currency": "EUR"},
    "museu_lumen": {"name": "Museu Lumen", "category": "entertainment", "city": "LISBON", "currency": "EUR"},
    "loja_atlantica": {"name": "Loja Atlantica", "category": "shopping", "city": "PORTO", "currency": "EUR"},
    "hotel_miradouro": {"name": "Hotel Miradouro", "category": "travel", "city": "LISBON", "currency": "EUR"},
    "gasthof_linde": {"name": "Gasthof Linde", "category": "dining_out", "city": "VIENNA", "currency": "EUR"},
    "pension_adler": {"name": "Pension Adler", "category": "travel", "city": "VIENNA", "currency": "EUR"},
    "liberty_bagels": {"name": "Liberty Bagel Co", "category": "dining_out", "city": "NEW YORK", "currency": "USD"},
    "corner_fresh": {"name": "Corner Fresh Market", "category": "groceries", "city": "NEW YORK", "currency": "USD"},
    "metrocab": {"name": "MetroCab Rides", "category": "transport", "city": "NEW YORK", "currency": "USD"},
    "skyline_deck": {"name": "Skyline Deck", "category": "entertainment", "city": "NEW YORK", "currency": "USD"},
    "harbor_lights": {"name": "Harbor Lights Hotel", "category": "travel", "city": "NEW YORK", "currency": "USD"},
    "pixelforge": {"name": "PixelForge", "category": "subscriptions", "city": "SAN FRANCISCO", "currency": "USD"},
    "cloudvault": {"name": "CloudVault Storage", "category": "subscriptions", "city": "SEATTLE", "currency": "USD"},
    # Investments (generator v1 investor, #294): a fund house and a fund read as one by its words
    # ("Mutual Fund", "MF"). No category: money put into an investment is not spending. None is
    # `online` (the noise's merchant list must not change for the other personas).
    "lumen_mf": {"name": "Lumen Mutual Fund", "vpa": "lumenfund.mf@zenora"},
    "brightoak_mf": {"name": "Brightoak MF", "vpa": "brightoak.mf@kestrel"},
    "lumen_mf_dividend": {"name": "Lumen MF Dividend"},
}

# People: landlords, family, friends, clients, employers. All invented.
PEOPLE: dict[str, dict] = {
    "ravi_kumar": {"name": "Ravi Kumar", "vpa": "ravikumar.rent@zenora"},
    "kiran_rao": {"name": "Kiran Rao", "vpa": "kiranrao77@kestrel"},
    "sunita_sharma": {"name": "Sunita Sharma", "vpa": "sunitasharma@amber"},
    "anil_sharma": {"name": "Anil Sharma", "vpa": "anil.sharma61@tapsy"},
    "meera_kapoor": {"name": "Meera Kapoor", "vpa": "meerakapoor@paykite"},
    "neha_verma": {"name": "Neha Verma", "vpa": "nehaverma02@paykite"},
    "aditya_singh": {"name": "Aditya Singh", "vpa": "adityasingh@amber"},
    "imran_shaikh": {"name": "Imran Shaikh", "vpa": "imranmilk@tapsy"},
    "lakshmi_iyer": {"name": "Lakshmi Iyer", "vpa": "lakshmiiyer@kestrel"},
    "acme": {"name": "Acme Infotech Pvt Ltd", "vpa": "acmeinfotech@zenora"},
    "sahyog": {"name": "Sahyog Textiles Pvt Ltd", "vpa": "sahyogtextiles@kestrel"},
    "bluepeak": {"name": "Bluepeak Media LLP", "vpa": "bluepeakmedia@tidewell"},
    "orchid_labs": {"name": "Orchid Labs Pvt Ltd", "vpa": "orchidlabs@zenora"},
    "northwind": {"name": "Northwind Studio", "vpa": "northwindstudio@kestrel"},
    "farhan_qureshi": {"name": "Farhan Qureshi", "vpa": "farhanq.rent@zenora"},
    "polaris_tech": {"name": "Polaris Systems Pvt Ltd", "vpa": "polarissystems@zenora"},
}


def party(key: str) -> dict:
    if key in MERCHANTS:
        return MERCHANTS[key]
    return PEOPLE[key]


# Well-known real Indian banks, apps and merchants. Tests assert none of these
# appear in the catalogue, fixtures or generated text (case-insensitive, whole word).
REAL_NAME_DENYLIST = (
    "HDFC", "ICICI", "SBI", "State Bank", "Axis", "Kotak", "Yes Bank", "IndusInd", "IDFC",
    "Bank of Baroda", "Canara", "Punjab National", "PNB", "Union Bank", "AU Small", "RBL",
    "Federal Bank", "IDBI", "Bandhan", "Standard Chartered", "Citi", "HSBC", "American Express",
    "Amex", "Paytm", "PhonePe", "Google Pay", "GPay", "BHIM", "Amazon", "Flipkart", "Swiggy",
    "Zomato", "Netflix", "Spotify", "Hotstar", "Uber", "Ola", "Rapido", "Simpl", "LazyPay",
    "ZestMoney", "Slice", "Cred", "MobiKwik", "Freecharge", "Airtel", "Jio", "Vodafone",
    "Bajaj", "Tata", "Reliance", "BigBasket", "Blinkit", "Zepto", "Myntra", "Nykaa",
    "IRCTC", "MakeMyTrip", "BookMyShow", "Razorpay", "BillDesk", "LIC",
)
