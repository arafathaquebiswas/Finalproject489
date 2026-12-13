# ========================================================================
# SAFETY CHECKLISTS START
# ========================================================================
"""Version 1 of the two critical-equipment checklists.

A checklist version is never edited once used: a change becomes a new version, and
every inspection records the version it was performed against.
"""

FIRE_V1 = [
    {"key": "access", "text": "Equipment is visible, signed and not blocked", "critical": True},
    {"key": "pressure", "text": "Extinguisher pressure gauge is in the green zone", "critical": True},
    {"key": "seal", "text": "Safety pin and tamper seal are intact", "critical": True},
    {"key": "hose", "text": "Hose and nozzle are undamaged and clear", "critical": False},
    {"key": "service_tag", "text": "Service tag is present and in date", "critical": False},
    {"key": "alarm", "text": "Nearest fire alarm call point works and is unobstructed", "critical": True},
    {"key": "exit", "text": "Nearest emergency exit is unlocked, lit and clear", "critical": True},
]

ELECTRICAL_V1 = [
    {"key": "panel_closed", "text": "Panel door closes and is labelled with a hazard sign", "critical": False},
    {"key": "no_exposed", "text": "No exposed live parts or missing covers", "critical": True},
    {"key": "no_heat", "text": "No burning smell, scorch marks or hot spots", "critical": True},
    {"key": "breakers", "text": "Breakers and switches are labelled and operate normally", "critical": False},
    {"key": "earthing", "text": "Earthing conductor is connected and undamaged", "critical": True},
    {"key": "cables", "text": "Cables are not frayed, overloaded or run under walkways", "critical": True},
    {"key": "clearance", "text": "One metre in front of the panel is clear and dry", "critical": False},
]

SEED = [
    ("FIRE", 1, "Fire safety equipment check", FIRE_V1),
    ("ELECTRICAL", 1, "Electrical panel and wiring check", ELECTRICAL_V1),
]

# ========================================================================
# SAFETY CHECKLISTS END
# ========================================================================
