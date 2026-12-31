package com.manikant.valo.packs.india

/**
 * The seed dictionary: common Indian merchants and billers with their category, so most spends
 * are named and categorised before the user corrects anything. Names only: no logos or other
 * marks. One line per merchant: `id|display name|category|aliases`, aliases separated by `;` and
 * written as banks print them (legal names, descriptors, UPI ID local parts). A biller adds
 * `|kind`, the kind of bill it sends (electricity, water, gas, phone, internet, tv). Every name and
 * alias is cleaned by the core's merchant aliases before matching, so casing and punctuation don't matter.
 */
internal object IndiaMerchants {

    val entries: List<SeedMerchant> by lazy {
        DATA.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
            val cells = line.split('|')
            require(cells.size == CELLS || cells.size == CELLS + 1) { "seed merchant line needs $CELLS cells: $line" }
            SeedMerchant(
                id = cells[0],
                displayName = cells[1],
                categoryId = cells[2],
                aliases = cells[3].split(';').map { it.trim() }.filter { it.isNotEmpty() },
                billKind = cells.getOrNull(CELLS),
            )
        }
    }

    private const val CELLS = 4

    private val DATA = """
        swiggy|Swiggy|food_delivery|Bundl Technologies;swiggy food
        zomato|Zomato|food_delivery|zomato order;zomatoonline
        eatsure|EatSure|food_delivery|
        faasos|Faasos|food_delivery|
        box8|Box8|food_delivery|
        behrouz|Behrouz Biryani|food_delivery|
        ovenstory|Oven Story Pizza|food_delivery|
        freshmenu|FreshMenu|food_delivery|
        rebelfoods|Rebel Foods|food_delivery|
        magicpin|magicpin|food_delivery|
        eatfit|EatFit|food_delivery|
        dunzo|Dunzo|groceries|dunzo daily
        swiggyinstamart|Swiggy Instamart|groceries|instamart
        blinkit|Blinkit|groceries|Grofers;blink commerce
        zepto|Zepto|groceries|Kiranakart Technologies
        bigbasket|BigBasket|groceries|bb now;Innovative Retail Concepts;bbdaily
        jiomart|JioMart|groceries|
        dmart|DMart|groceries|Avenue Supermarts;d mart;dmart ready
        reliancefresh|Reliance Fresh|groceries|
        reliancesmart|Reliance Smart|groceries|smart bazaar;reliance smart bazaar
        moresupermarket|More Supermarket|groceries|more retail;more megastore
        spencers|Spencer's|groceries|spencers retail
        naturesbasket|Nature's Basket|groceries|
        starbazaar|Star Bazaar|groceries|star market
        ratnadeep|Ratnadeep Supermarket|groceries|
        heritagefresh|Heritage Fresh|groceries|
        bigbazaar|Big Bazaar|groceries|
        easyday|Easyday|groceries|
        spar|SPAR Hypermarket|groceries|
        lulu|Lulu Hypermarket|groceries|lulu mall
        vishalmegamart|Vishal Mega Mart|groceries|
        countrydelight|Country Delight|groceries|
        milkbasket|Milkbasket|groceries|
        licious|Licious|groceries|Delightful Gourmet
        freshtohome|FreshToHome|groceries|
        amazonfresh|Amazon Fresh|groceries|
        flipkartminutes|Flipkart Minutes|groceries|
        otipy|Otipy|groceries|
        motherdairy|Mother Dairy|groceries|
        nandini|Nandini Milk Parlour|groceries|kmf nandini
        amul|Amul|groceries|amul parlour
        akshayakalpa|Akshayakalpa|groceries|
        pothys|Pothys Supermarket|groceries|
        nilgiris|Nilgiris|groceries|
        foodhall|Foodhall|groceries|
        starbucks|Starbucks|dining_out|Tata Starbucks
        ccd|Cafe Coffee Day|dining_out|coffee day;ccd cafe
        chaayos|Chaayos|dining_out|Sunshine Teahouse
        chaipoint|Chai Point|dining_out|
        thirdwave|Third Wave Coffee|dining_out|
        bluetokai|Blue Tokai Coffee|dining_out|
        mcdonalds|McDonald's|dining_out|mcdonald;Hardcastle Restaurants;Connaught Plaza Restaurants
        dominos|Domino's Pizza|dining_out|Jubilant Foodworks;dominos pizza
        pizzahut|Pizza Hut|dining_out|
        kfc|KFC|dining_out|
        burgerking|Burger King|dining_out|Restaurant Brands Asia
        subway|Subway|dining_out|
        haldirams|Haldiram's|dining_out|haldiram
        bikanervala|Bikanervala|dining_out|
        barbequenation|Barbeque Nation|dining_out|
        wowmomo|Wow! Momo|dining_out|
        theobroma|Theobroma|dining_out|
        saravanabhavan|Saravana Bhavan|dining_out|hotel saravana bhavan
        a2b|Adyar Ananda Bhavan|dining_out|a2b adyar ananda bhavan
        mtr|MTR Restaurant|dining_out|mavalli tiffin rooms
        paradisebiryani|Paradise Biryani|dining_out|paradise food court
        biryanibykilo|Biryani By Kilo|dining_out|
        tacobell|Taco Bell|dining_out|
        dunkin|Dunkin'|dining_out|dunkin donuts
        baskinrobbins|Baskin Robbins|dining_out|
        naturalsicecream|Natural Ice Cream|dining_out|
        keventers|Keventers|dining_out|
        belgianwaffle|The Belgian Waffle Co.|dining_out|belgian waffle
        krispykreme|Krispy Kreme|dining_out|
        mainlandchina|Mainland China|dining_out|
        sagarratna|Sagar Ratna|dining_out|
        rameshwaramcafe|The Rameshwaram Cafe|dining_out|rameshwaram cafe
        truffles|Truffles|dining_out|
        socialoffline|Social|dining_out|impresario
        uber|Uber|transport|Uber India Systems;uber trip;ubertrip;uber rides
        ola|Ola|transport|ANI Technologies;olacabs;ola cabs;ola money
        rapido|Rapido|transport|Roppen Transportation
        blusmart|BluSmart|transport|
        nammayatri|Namma Yatri|transport|
        indrive|inDrive|transport|
        meru|Meru Cabs|transport|
        quickride|Quick Ride|transport|
        yulu|Yulu|transport|
        bounce|Bounce|transport|
        vogo|Vogo|transport|
        dmrc|Delhi Metro|transport|Delhi Metro Rail Corporation;dmrc metro
        mumbaimetro|Mumbai Metro|transport|mmrda metro;mumbai metro one
        nammametro|Namma Metro|transport|BMRCL;bangalore metro
        hydmetro|Hyderabad Metro|transport|L&T Metro Rail;ltmrhl
        chennaimetro|Chennai Metro|transport|CMRL
        kolkatametro|Kolkata Metro|transport|
        best|BEST Bus|transport|brihanmumbai electric supply and transport
        ksrtc|KSRTC|transport|
        msrtc|MSRTC|transport|
        tsrtc|TSRTC|transport|tgsrtc
        apsrtc|APSRTC|transport|
        fastag|FASTag Recharge|transport|netc fastag;fastag toll
        parkplus|Park+|transport|park plus;parkplus
        indianoil|IndianOil|fuel|IOCL;Indian Oil Corporation;indian oil
        bharatpetroleum|Bharat Petroleum|fuel|BPCL;bharat petro
        hindustanpetroleum|Hindustan Petroleum|fuel|HPCL;hp petrol pump
        shell|Shell|fuel|shell india markets
        nayara|Nayara Energy|fuel|essar oil;essar petrol
        jiobp|Jio-bp|fuel|reliance bp mobility;jio bp
        amazon|Amazon|shopping|amzn;amzn pay;amazon pay;amazon in;amazon seller services;amazon india
        flipkart|Flipkart|shopping|Flipkart Internet;fkrt;flipkart payments
        myntra|Myntra|shopping|Myntra Designs
        ajio|AJIO|shopping|reliance ajio
        meesho|Meesho|shopping|Fashnear Technologies
        nykaa|Nykaa|shopping|FSN E-Commerce;nykaa fashion
        tatacliq|Tata CLiQ|shopping|tata cliq
        snapdeal|Snapdeal|shopping|
        shopsy|Shopsy|shopping|
        firstcry|FirstCry|shopping|Brainbees Solutions
        lenskart|Lenskart|shopping|
        croma|Croma|shopping|Infiniti Retail
        reliancedigital|Reliance Digital|shopping|
        vijaysales|Vijay Sales|shopping|
        decathlon|Decathlon|shopping|decathlon sports
        ikea|IKEA|shopping|
        pepperfry|Pepperfry|shopping|
        urbanladder|Urban Ladder|shopping|
        westside|Westside|shopping|trent westside
        pantaloons|Pantaloons|shopping|
        lifestyle|Lifestyle|shopping|lifestyle international
        shoppersstop|Shoppers Stop|shopping|
        maxfashion|Max Fashion|shopping|max retail
        zudio|Zudio|shopping|
        hm|H&M|shopping|h and m;hennes mauritz
        zara|Zara|shopping|inditex trent
        uniqlo|Uniqlo|shopping|
        marksandspencer|Marks & Spencer|shopping|marks spencer
        trends|Reliance Trends|shopping|
        bata|Bata|shopping|
        puma|Puma|shopping|
        adidas|Adidas|shopping|
        nike|Nike|shopping|
        titan|Titan|shopping|titan company
        tanishq|Tanishq|shopping|
        caratlane|CaratLane|shopping|
        boat|boAt|shopping|imagine marketing
        applestore|Apple Store|shopping|apple india
        samsung|Samsung|shopping|samsung india electronics
        xiaomi|Xiaomi|shopping|mi store;mi india
        oneplus|OnePlus|shopping|
        purplle|Purplle|shopping|
        mamaearth|Mamaearth|shopping|honasa consumer
        sugarcosmetics|SUGAR Cosmetics|shopping|
        bewakoof|Bewakoof|shopping|
        soulededstore|The Souled Store|shopping|souled store
        peterengland|Peter England|shopping|
        raymond|Raymond|shopping|
        fabindia|Fabindia|shopping|
        biba|Biba|shopping|
        manyavar|Manyavar|shopping|vedant fashions
        hamleys|Hamleys|shopping|
        crossword|Crossword|shopping|
        airtel|Airtel|bills_utilities|Bharti Airtel;airtel prepaid;airtel postpaid;airtel xstream|phone
        jio|Jio|bills_utilities|Reliance Jio;jio prepaid;jio recharge;jiofiber;jio fiber|phone
        vi|Vi|bills_utilities|Vodafone Idea;vodafone;idea cellular|phone
        bsnl|BSNL|bills_utilities|Bharat Sanchar Nigam|phone
        mtnl|MTNL|bills_utilities||phone
        actfibernet|ACT Fibernet|bills_utilities|atria convergence|internet
        hathway|Hathway|bills_utilities||internet
        excitel|Excitel|bills_utilities||internet
        tataplay|Tata Play|bills_utilities|tata sky|tv
        dishtv|Dish TV|bills_utilities||tv
        airteldth|Airtel Digital TV|bills_utilities||tv
        sundirect|Sun Direct|bills_utilities||tv
        bescom|BESCOM|bills_utilities|bangalore electricity supply|electricity
        msedcl|MSEDCL|bills_utilities|mahavitaran;maharashtra state electricity|electricity
        tatapower|Tata Power|bills_utilities|tata power ddl;tpddl|electricity
        adanielectricity|Adani Electricity|bills_utilities|adani electricity mumbai|electricity
        bsesrajdhani|BSES Rajdhani|bills_utilities||electricity
        bsesyamuna|BSES Yamuna|bills_utilities||electricity
        cesc|CESC|bills_utilities||electricity
        tangedco|TANGEDCO|bills_utilities|TNEB;tamil nadu electricity|electricity
        kseb|KSEB|bills_utilities|kerala state electricity|electricity
        tsspdcl|TSSPDCL|bills_utilities||electricity
        apspdcl|APSPDCL|bills_utilities||electricity
        uppcl|UPPCL|bills_utilities||electricity
        pspcl|PSPCL|bills_utilities||electricity
        wbsedcl|WBSEDCL|bills_utilities||electricity
        torrentpower|Torrent Power|bills_utilities||electricity
        mgvcl|MGVCL|bills_utilities||electricity
        bwssb|BWSSB|bills_utilities|bangalore water supply|water
        delhijalboard|Delhi Jal Board|bills_utilities|djb|water
        mahanagargas|Mahanagar Gas|bills_utilities|mgl|gas
        igl|Indraprastha Gas|bills_utilities|igl gas|gas
        adanigas|Adani Total Gas|bills_utilities|adani gas|gas
        gujaratgas|Gujarat Gas|bills_utilities||gas
        hpgas|HP Gas|bills_utilities||gas
        bharatgas|Bharat Gas|bills_utilities||gas
        indane|Indane Gas|bills_utilities|indane|gas
        bbmp|BBMP Property Tax|bills_utilities|
        mcgm|MCGM Property Tax|bills_utilities|
        nobroker|NoBroker|rent|nobroker rent;nobroker technologies
        nestaway|Nestaway|rent|
        credrentpay|CRED RentPay|rent|cred rent
        housingrent|Housing.com Rent|rent|housing com rent
        magicbricksrent|MagicBricks Rent|rent|
        bajajfinance|Bajaj Finance|emi_loans|bajaj finserv;bajaj fin emi
        tatacapital|Tata Capital|emi_loans|
        homecredit|Home Credit|emi_loans|home credit india
        hdbfinancial|HDB Financial Services|emi_loans|
        muthoot|Muthoot Finance|emi_loans|
        manappuram|Manappuram Finance|emi_loans|
        lichfl|LIC Housing Finance|emi_loans|
        pnbhousing|PNB Housing Finance|emi_loans|
        abfl|Aditya Birla Finance|emi_loans|aditya birla capital
        ltfinance|L&T Finance|emi_loans|
        mahindrafinance|Mahindra Finance|emi_loans|
        chola|Cholamandalam Finance|emi_loans|cholamandalam
        shriram|Shriram Finance|emi_loans|
        kreditbee|KreditBee|emi_loans|
        moneyview|Money View|emi_loans|
        navi|Navi|emi_loans|navi finserv
        kissht|Kissht|emi_loans|
        zestmoney|ZestMoney|emi_loans|
        lendingkart|Lendingkart|emi_loans|
        cashe|CASHe|emi_loans|
        fibe|Fibe|emi_loans|earlysalary
        poonawalla|Poonawalla Fincorp|emi_loans|
        iifl|IIFL Finance|emi_loans|
        herofincorp|Hero FinCorp|emi_loans|
        tvscredit|TVS Credit|emi_loans|
        netflix|Netflix|subscriptions|netflix com
        primevideo|Amazon Prime|subscriptions|amazon prime;prime video;primevideo
        hotstar|JioHotstar|subscriptions|disney hotstar;Novi Digital;jiohotstar
        jiocinema|JioCinema|subscriptions|
        sonyliv|SonyLIV|subscriptions|sony liv
        zee5|ZEE5|subscriptions|
        spotify|Spotify|subscriptions|spotify india
        youtubepremium|YouTube Premium|subscriptions|youtube;youtubepremium
        googleplay|Google Play|subscriptions|google play store
        googleone|Google One|subscriptions|
        icloud|iCloud|subscriptions|apple icloud
        appleservices|Apple Services|subscriptions|apple com bill;itunes
        microsoft365|Microsoft 365|subscriptions|microsoft;office 365
        gaana|Gaana|subscriptions|
        jiosaavn|JioSaavn|subscriptions|saavn
        wynk|Wynk Music|subscriptions|
        audible|Audible|subscriptions|
        kindleunlimited|Kindle Unlimited|subscriptions|
        timesprime|Times Prime|subscriptions|
        linkedin|LinkedIn Premium|subscriptions|linkedin
        canva|Canva|subscriptions|
        adobe|Adobe|subscriptions|adobe systems
        dropbox|Dropbox|subscriptions|
        aha|aha|subscriptions|aha video
        sunnxt|Sun NXT|subscriptions|
        mxplayer|MX Player|subscriptions|
        discoveryplus|discovery+|subscriptions|discovery plus
        swiggyone|Swiggy One|subscriptions|
        zomatogold|Zomato Gold|subscriptions|
        apollopharmacy|Apollo Pharmacy|health|apollo pharma
        medplus|MedPlus|health|
        netmeds|Netmeds|health|
        pharmeasy|PharmEasy|health|
        tata1mg|Tata 1mg|health|1mg
        truemeds|Truemeds|health|
        wellnessforever|Wellness Forever|health|
        frankross|Frank Ross|health|
        practo|Practo|health|
        apollohospitals|Apollo Hospitals|health|
        fortis|Fortis Healthcare|health|fortis hospital
        maxhealthcare|Max Healthcare|health|max hospital
        manipalhospitals|Manipal Hospitals|health|
        narayanahealth|Narayana Health|health|
        aster|Aster Hospitals|health|aster dm healthcare
        lalpathlabs|Dr Lal PathLabs|health|lal path labs
        thyrocare|Thyrocare|health|
        metropolis|Metropolis Healthcare|health|
        srl|SRL Diagnostics|health|agilus diagnostics
        healthians|Healthians|health|
        redcliffe|Redcliffe Labs|health|
        cultfit|cult.fit|health|curefit;cult fit
        healthifyme|HealthifyMe|health|
        starhealth|Star Health Insurance|health|
        nivabupa|Niva Bupa|health|max bupa
        carehealth|Care Health Insurance|health|religare health
        byjus|BYJU'S|education|think and learn
        unacademy|Unacademy|education|sorting hat technologies
        vedantu|Vedantu|education|
        upgrad|upGrad|education|
        coursera|Coursera|education|
        udemy|Udemy|education|
        physicswallah|Physics Wallah|education|pw
        simplilearn|Simplilearn|education|
        greatlearning|Great Learning|education|
        toppr|Toppr|education|
        allen|ALLEN Career Institute|education|allen
        aakash|Aakash Institute|education|aakash educational
        fiitjee|FIITJEE|education|
        testbook|Testbook|education|
        adda247|Adda247|education|
        scaler|Scaler|education|interviewbit
        duolingo|Duolingo|education|
        irctc|IRCTC|travel|irctc e ticketing;indian railway catering
        makemytrip|MakeMyTrip|travel|mmt
        goibibo|Goibibo|travel|ibibo group
        cleartrip|Cleartrip|travel|
        yatra|Yatra|travel|yatra online
        easemytrip|EaseMyTrip|travel|
        ixigo|ixigo|travel|le travenues
        redbus|redBus|travel|
        abhibus|AbhiBus|travel|
        indigo|IndiGo|travel|InterGlobe Aviation
        airindia|Air India|travel|
        akasaair|Akasa Air|travel|snv aviation
        spicejet|SpiceJet|travel|
        airindiaexpress|Air India Express|travel|
        oyo|OYO|travel|oravel stays;oyo rooms
        treebo|Treebo Hotels|travel|
        fabhotels|FabHotels|travel|
        airbnb|Airbnb|travel|
        bookingcom|Booking.com|travel|booking com
        agoda|Agoda|travel|
        tajhotels|Taj Hotels|travel|indian hotels company
        thomascook|Thomas Cook|travel|
        zoomcar|Zoomcar|travel|
        savaari|Savaari|travel|
        bookmyshow|BookMyShow|entertainment|Bigtree Entertainment;bms
        pvrinox|PVR INOX|entertainment|pvr cinemas;inox leisure;pvr
        cinepolis|Cinepolis|entertainment|
        district|District|entertainment|paytm insider;insider in
        dream11|Dream11|entertainment|sporta technologies
        mpl|MPL|entertainment|mobile premier league
        timezone|Timezone|entertainment|
        smaaash|Smaaash|entertainment|
        wonderla|Wonderla|entertainment|wonderla holidays
        imagica|Imagica|entertainment|adlabs imagica
        steam|Steam|entertainment|steam games;valve
        playstation|PlayStation Store|entertainment|sony playstation
        xbox|Xbox|entertainment|
    """.trimIndent()
}

/** One seed dictionary entry. */
internal data class SeedMerchant(
    val id: String,
    val displayName: String,
    val categoryId: String,
    val aliases: List<String>,
    /** The kind of bill a biller sends: electricity, water, gas, phone, internet or tv. */
    val billKind: String? = null,
)
