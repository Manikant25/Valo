package com.manikant.valo.packs.india

/** The bank and UPI apps whose notifications Valo reads in India. */
internal object IndiaApps {
    /**
     * Package ids only, of widely used Indian bank and UPI apps, as published on their Play
     * Store listings. Kept in this one place; verify against the store before each release.
     */
    val PACKAGES: Set<String> = setOf(
        // UPI and payment apps
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "com.dreamplug.androidapp",
        "com.mobikwik_new",
        "com.naviapp",
        "money.jupiter",
        "com.epifi.paisa",
        "indwin.c3.shareapp",
        "com.enstage.wibmo.hdfc",
        // Bank apps
        "com.snapwork.hdfc",
        "com.csam.icici.bank.imobile",
        "com.sbi.lotusintouch",
        "com.sbi.SBIFreedomPlus",
        "com.axis.mobile",
        "com.msf.kbank.mobile",
        "com.bankofbaroda.mconnect",
        "com.Version1",
        "com.idfcfirstbank.optimus",
        "com.fss.indus",
        "com.canarabank.mobility",
        "com.infrasoft.uboi",
        "com.fedmobile",
    )
}
