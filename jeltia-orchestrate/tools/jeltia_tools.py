"""
jeltia_tools.py
Herramientas deterministas para los agentes de JELTIA.
Sin IA — siempre devuelven el mismo resultado para la misma entrada.

Detecta medicación crítica (anticoagulantes y antiagregantes)
con nombres genéricos y marcas comerciales de Argentina y México.
"""

from ibm_watsonx_orchestrate.agent_builder.tools import tool, ToolPermission


# ── Catálogos ─────────────────────────────────────────────────────────────────

ANTICOAGULANTES = {
    # Genérico          : marcas comerciales LATAM
    "acenocumarol":      ["sintrom", "neosintrom"],
    "warfarina":         ["coumadin", "aldocumar"],
    "dabigatran":        ["pradaxa"],
    "rivaroxaban":       ["xarelto"],
    "apixaban":          ["eliquis"],
    "edoxaban":          ["lixiana", "savaysa"],
    "heparina":          ["heparina sódica", "heparina cálcica"],
    "enoxaparina":       ["clexane", "lovenox"],
    "fondaparinux":      ["arixtra"],
    "argatroban":        ["argatroban"],
    "bivalirudina":      ["angiomax"],
}

ANTIAGREGANTES = {
    "aspirina":          ["asa", "acido acetilsalicilico", "aspirineta", "rhonal", "bayer aspirin"],
    "clopidogrel":       ["plavix", "iscover", "clopidogrel teva"],
    "ticagrelor":        ["brilinta", "brilique"],
    "prasugrel":         ["efient", "effient"],
    "ticlopidina":       ["ticlid"],
    "dipiridamol":       ["persantine", "curantyl"],
    "cilostazol":        ["pletal"],
    "abciximab":         ["reopro"],
    "eptifibatida":      ["integrilin"],
    "tirofiban":         ["aggrastat"],
}

ESPECIALIDADES = {
    "cardiología":   ["corazón", "cardíaco", "cardíaca", "ekg", "ecg", "electrocardiograma",
                      "ecocardiograma", "fracción de eyección", "fevi", "arritmia",
                      "hipertensión", "presión arterial", "colesterol", "ldl", "hdl",
                      "triglicéridos", "infarto", "angina", "stent", "marcapasos",
                      "anticoagulado", "anticoagulante", "antiagregante"],
    "laboratorio":   ["glucemia", "glucosa", "hemoglobina", "hematocrito", "leucocitos",
                      "plaquetas", "creatinina", "urea", "ácido úrico", "tsh", "t4",
                      "ferritina", "proteína c reactiva", "pcr", "eritrosedimentación",
                      "hepatograma", "bilirrubina", "got", "gpt", "ggt", "rin", "rni",
                      "tiempo de protrombina", "tiempo de trombina", "fibrinógeno"],
    "neumonología":  ["pulmón", "pulmonar", "espirometría", "radiografía de tórax",
                      "rx tórax", "tomografía de tórax", "asma", "epoc", "bronquitis",
                      "neumonía", "derrame pleural", "oximetría", "saturación"],
    "neurología":    ["cerebro", "cerebral", "resonancia magnética", "rm", "tac cerebral",
                      "doppler", "electroencefalograma", "eeg", "migraña",
                      "accidente cerebrovascular", "acv", "ait", "convulsión"],
    "endocrinología":["diabetes", "diabético", "insulina", "hipoglucemia", "hiperglucemia",
                      "tiroides", "hipotiroidismo", "hipertiroidismo", "bocio",
                      "hemoglobina glicosilada", "hba1c"],
    "traumatología": ["fractura", "luxación", "radiografía", "rx", "hueso", "articulación",
                      "columna", "rodilla", "cadera", "hombro", "densitometría", "osteoporosis"],
    "gastroenterología": ["endoscopía", "colonoscopía", "ecografía abdominal", "hígado",
                          "páncreas", "vesícula", "colon", "intestino", "reflujo", "úlcera"],
    "nefrología":    ["riñón", "renal", "proteinuria", "clearance", "depuración",
                      "diálisis", "filtrado glomerular"],
}


# ── Herramientas ──────────────────────────────────────────────────────────────

@tool(
    name="detectar_medicacion_critica",
    description=(
        "Detecta si el texto de un documento médico menciona anticoagulantes o "
        "antiagregantes (nombres genéricos y marcas comerciales de Argentina y México). "
        "Devuelve una lista de hallazgos con el tipo de medicamento y el término encontrado. "
        "Si no hay medicación crítica, devuelve lista vacía."
    ),
    permission=ToolPermission.READ_ONLY,
)
def detectar_medicacion_critica(texto: str) -> dict:
    """
    Parámetros
    ----------
    texto : str
        Texto extraído del documento médico (puede ser el resultado del Lector).

    Retorna
    -------
    dict con claves:
        anticoagulantes : list[str]  — términos detectados
        antiagregantes  : list[str]  — términos detectados
        alerta          : bool       — True si hay al menos uno
        resumen         : str        — texto corto para mostrar al usuario
    """
    texto_lower = texto.lower()
    encontrados_anticoag = []
    encontrados_antiagr  = []

    for generico, marcas in ANTICOAGULANTES.items():
        if generico in texto_lower:
            encontrados_anticoag.append(generico)
        for marca in marcas:
            if marca in texto_lower and marca not in encontrados_anticoag:
                encontrados_anticoag.append(marca)

    for generico, marcas in ANTIAGREGANTES.items():
        if generico in texto_lower:
            encontrados_antiagr.append(generico)
        for marca in marcas:
            if marca in texto_lower and marca not in encontrados_antiagr:
                encontrados_antiagr.append(marca)

    alerta = bool(encontrados_anticoag or encontrados_antiagr)

    partes = []
    if encontrados_anticoag:
        partes.append("ANTICOAGULADO: " + ", ".join(encontrados_anticoag))
    if encontrados_antiagr:
        partes.append("ANTIAGREGADO: " + ", ".join(encontrados_antiagr))
    resumen = " | ".join(partes) if partes else "Sin medicación crítica detectada."

    return {
        "anticoagulantes": encontrados_anticoag,
        "antiagregantes":  encontrados_antiagr,
        "alerta":          alerta,
        "resumen":         resumen,
    }


@tool(
    name="clasificar_especialidad",
    description=(
        "Clasifica el texto de un documento médico en una o más especialidades médicas "
        "(cardiología, laboratorio, neumonología, neurología, endocrinología, traumatología, "
        "gastroenterología, nefrología). "
        "Devuelve la especialidad principal y todas las detectadas."
    ),
    permission=ToolPermission.READ_ONLY,
)
def clasificar_especialidad(texto: str) -> dict:
    """
    Parámetros
    ----------
    texto : str
        Texto extraído del documento médico.

    Retorna
    -------
    dict con claves:
        especialidad_principal : str        — especialidad con más coincidencias
        especialidades         : list[str]  — todas las especialidades detectadas
        confianza              : str        — "alta" / "media" / "baja"
    """
    texto_lower = texto.lower()
    puntajes: dict[str, int] = {}

    for especialidad, palabras_clave in ESPECIALIDADES.items():
        puntaje = sum(1 for palabra in palabras_clave if palabra in texto_lower)
        if puntaje > 0:
            puntajes[especialidad] = puntaje

    if not puntajes:
        return {
            "especialidad_principal": "general",
            "especialidades":         ["general"],
            "confianza":              "baja",
        }

    ordenadas      = sorted(puntajes.items(), key=lambda x: x[1], reverse=True)
    principal      = ordenadas[0][0]
    todas          = [e for e, _ in ordenadas]
    puntaje_max    = ordenadas[0][1]
    confianza      = "alta" if puntaje_max >= 3 else ("media" if puntaje_max >= 2 else "baja")

    return {
        "especialidad_principal": principal,
        "especialidades":         todas,
        "confianza":              confianza,
    }
