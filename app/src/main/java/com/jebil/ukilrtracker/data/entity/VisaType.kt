package com.jebil.ukilrtracker.data.entity

enum class VisaType(val displayName: String, val yearsToILR: Int) {
    SKILLED_WORKER("Skilled Worker", 5),
    HEALTH_AND_CARE("Health and Care Worker", 5),
    GLOBAL_TALENT("Global Talent", 3), 
    GLOBAL_TALENT_5("Global Talent (5 Year Route)", 5),
    INNOVATOR_FOUNDER("Innovator Founder", 3),
    SCALE_UP("Scale-up", 5),
    MINISTER_OF_RELIGION("Minister of Religion", 5),
    INTERNATIONAL_SPORTSSPERSON("International Sportsperson", 5),
    ANCESTRY("UK Ancestry", 5),
    PARTNER("Family (Partner)", 5),
    PARTNER_2YEAR("Family (Partner - 2 Year Route)", 2),
    SKILLED_WORKER_DEPENDANT("Skilled Worker Dependant", 5),
    LONG_RESIDENCE("Long Residence (10 Years)", 10),
    STUDENT("Student (No direct ILR)", 0),
    GRADUATE("Graduate (No direct ILR)", 0),
    YOUTH_MOBILITY("Youth Mobility (No direct ILR)", 0)
}
