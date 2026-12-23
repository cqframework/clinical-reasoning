library Dates version '0.1.0'

using FHIR version '4.0.1'

parameter AsOf DateTime default Now()

context Patient

define "Before 2026": AsOf < @2026-01-01T
