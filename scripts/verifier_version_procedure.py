#!/usr/bin/env python3
"""Refuse un numéro de version écrit en dur dans la procédure Play Console.

La procédure vaut pour toute version : elle écrit `X.Y.Z` et `<code>`. Seul un passage qui
commence par « Exemple : » peut citer un vrai numéro, jusqu'à la fin de son paragraphe.

    python3 scripts/verifier_version_procedure.py [fichier…]
"""
import re
import sys
from pathlib import Path

PROCEDURE = Path(__file__).resolve().parent.parent / "docs" / "procedure-play-console.md"

EXEMPLE = re.compile(r"\bExemple\s*:.*?(?=\n[ \t]*\n|\Z)", re.DOTALL)
# 0.1.0 ou v0.1.0, et les notes de version nommées d'après le versionCode (100.txt).
VERSION = re.compile(r"(?<![\w.])v?\d+\.\d+\.\d+(?!\w|\.\d)|(?<![\w.])\d+\.txt\b")


def numeros_en_dur(texte):
    """Liste des (ligne, numéro) trouvés hors des exemples."""
    # Les exemples sont vidés sans toucher aux sauts de ligne, pour garder les bons numéros de ligne.
    texte = EXEMPLE.sub(lambda m: "\n" * m.group().count("\n"), texte)
    return [
        (n, m.group())
        for n, ligne in enumerate(texte.split("\n"), 1)
        for m in VERSION.finditer(ligne)
    ]


def main(chemins):
    erreurs = 0
    for chemin in chemins or [PROCEDURE]:
        for ligne, numero in numeros_en_dur(Path(chemin).read_text(encoding="utf-8")):
            erreurs += 1
            print(f"{chemin}:{ligne} : « {numero} » est écrit en dur, mettre X.Y.Z ou <code>")
    if not erreurs:
        print("Aucun numéro de version en dur.")
    return 1 if erreurs else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
