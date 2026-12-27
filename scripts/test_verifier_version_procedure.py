"""python3 -m unittest discover -s scripts"""
import unittest

from verifier_version_procedure import PROCEDURE, numeros_en_dur


class NumerosEnDur(unittest.TestCase):
    def test_la_procedure_actuelle_passe(self):
        self.assertEqual(numeros_en_dur(PROCEDURE.read_text(encoding="utf-8")), [])

    def test_une_version_en_dur_est_refusee(self):
        texte = "Récupérer\nl'étiquette `v0.1.0` → `myown-<appli>-v0.1.0-play`\nImporter `myown-<appli>-0.1.0.aab`."
        self.assertEqual(numeros_en_dur(texte), [(2, "v0.1.0"), (2, "v0.1.0"), (3, "0.1.0")])

    def test_des_notes_de_version_en_dur_sont_refusees(self):
        self.assertEqual(numeros_en_dur("`fr-FR/changelogs/100.txt`"), [(1, "100.txt")])

    def test_la_forme_generale_passe(self):
        self.assertEqual(numeros_en_dur("`vX.Y.Z`, `changelogs/<code>.txt`, étape 5.3, `full_description.txt`"), [])

    def test_un_exemple_passe_mais_pas_le_reste(self):
        texte = "Exemple : pour la 0.2.0, notes de\nversion `200.txt`.\n\nImporter la 0.2.0."
        self.assertEqual(numeros_en_dur(texte), [(4, "0.2.0")])

    def test_une_version_en_fin_de_phrase_est_refusee(self):
        self.assertEqual(numeros_en_dur("Publier la 0.3.0."), [(1, "0.3.0")])


if __name__ == "__main__":
    unittest.main()
