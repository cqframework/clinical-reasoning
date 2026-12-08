library CompositeComponentB

using FHIR version '4.0.1'

parameter "Measurement Period" Interval<DateTime>

context Patient

// Boolean-basis proportion component for composite-measure tests.
// Over the synthetic 4-patient group (birth years 1950, 1960, 1990, 2010) with
// a Measurement Period starting 2024-01-01, the Numerator (age >= 30) selects
// the 1950, 1960 and 1990 patients, giving a component score of 3/4 = 0.75.

define "Initial Population":
  exists (["Encounter"])

define "Denominator":
  "Initial Population"

define "Numerator":
  AgeInYearsAt(start of "Measurement Period") >= 30
