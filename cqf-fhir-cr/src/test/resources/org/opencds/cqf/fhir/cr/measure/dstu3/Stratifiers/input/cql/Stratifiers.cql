library Stratifiers

using FHIR version '3.0.0'

include FHIRHelpers version '3.0.0'

context Patient

define "Is Patient": true
define "Is Female": Patient.gender = 'female'
define "Gender": Patient.gender.value
define "Encounters": [Encounter]
define "Finished Encounters": [Encounter] E where E.status = 'finished'
define function "Encounter Status"(encounter Encounter): encounter.status.value
