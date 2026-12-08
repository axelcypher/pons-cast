# Review-Tests 02-receiver, Versuch 1

Unverändert vom Reviewer. Verbleib:

- `Platz bleibt nach der Antwort ueber die Frist hinaus belegt` (R1-M1): behoben, mit umgekehrter
  Erwartung übernommen als `HttpServerTest` „Tröpfeln nach der Antwort gibt den Platz nach kurzer
  Frist frei“.
- `neue Engine nach Umbenennen nimmt mitgeschnittenen Befehl erneut an` (R1-N1): belegt eine
  bekannte Grenze (siehe `docs/receiver.md`, „Annahmen und Grenzen“), nicht übernommen, bis
  `ReceiverEngine` einen veränderlichen Namen bekommt.
