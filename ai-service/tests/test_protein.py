"""Reading a protein requirement out of the user's own words (app/protein.py)."""

import pytest

from app.protein import min_protein_from


@pytest.mark.parametrize("message, grams", [
    # a stated figure
    ("I need at least 40 grams of protein and can spend up to 20 dollars.", 40),
    ("Something under 6 dollars with at least 30 grams of protein.", 30),
    ("40g+ protein please", 40),
    ("a 35-gram protein lunch", 35),
    ("dinner with 40 grams of lean protein", 40),
    ("30-40 g of protein", 30),                               # a range: its lower end
    ("37.5 g of protein or more", 37.5),
    ("protein: at least 35 g", 35),
    ("Protein: 25g, no nuts", 25),
    ("protein should be over 25 g", 25),
    ("no less than 40 g of protein", 40),
    ("nothing under 30 g protein", 30),
    # words without a figure mean the 10 g threshold
    ("I want a high-protein dinner tonight, under 15 dollars", 10),
    ("HIGH PROTEIN lunch", 10),
    ("something high in protein", 10),
    ("a protein-rich breakfast", 10),
    ("plenty of protein, please", 10),
    ("Big protein meal after the gym", 10),
    ("Muscle gain meal, 12 dollars or less, no dairy.", 10),
    ("I'm trying to build muscle", 10),
    # the strictest one wins
    ("high protein, at least 25g protein", 25),
    ("high protein, and at least 5 g of protein", 10),
])
def test_a_requirement_is_read(message, grams):
    assert min_protein_from(message) == grams


@pytest.mark.parametrize("message", [
    "Dinner under 10 dollars.",
    "",
    "no protein powder",
    "at least 40 grams of carbs",
    "low protein dinner",
    "after the gym",
    # not a minimum
    "under 20 g of protein",
    "no more than 20 grams of protein",
    "about 30 g protein",
    # a daily total says nothing about one meal
    "I need 120 grams of protein a day",
    "My daily goal is at least 120 g of protein",
    "1.6 g protein per kg",
    # negated
    "not high protein please",
    "I don't need high protein",
    "I don’t need high protein",                              # typographic apostrophe
    "it doesn't have to be high protein",
    "not too high in protein",
    "no need for high protein",
    "I don't need 40 g of protein",
    "anything but high protein",
    "high protein isn't necessary",
    "high protein doesn't matter",
])
def test_no_requirement_is_invented(message):
    assert min_protein_from(message) is None


@pytest.mark.parametrize("message", [
    "High protein, under 4 dollars, no wheat.",
    "no dairy, high-protein",
    "I don't eat fish but I want a high protein lunch",
    "not only high protein but also tasty",
    "why not high protein tonight?",
    "Not high protein yesterday, so high protein today",      # one negated mention does not cancel the other
])
def test_a_negation_that_belongs_to_something_else_does_not_cancel_the_requirement(message):
    assert min_protein_from(message) == 10
