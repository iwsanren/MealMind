package com.mealmind.service.risk;

import com.mealmind.model.RiskGuardResult;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Last-line compliance check before a reply goes out: scans text for
 * high-risk health/medical phrasing and, if any is found, tells the caller
 * to swap in a conservative fixed message instead of sending the draft as-is.
 */
@Service
public class RiskGuardService {

    // ai-service has a port of these rules (app/fake_backend.py); keep the two in sync. Both test suites read the
    // same case table (src/test/resources/risk/risk-guard-cases.json), so a rule changed on one side only fails a test.
    // The patterns are written out the same way on both sides: explicit ASCII boundaries and single spaces instead of
    // \b and \s, whose meaning differs between Java and Python. They run on lower-cased text with every run of
    // whitespace collapsed.
    private static final Pattern WHITESPACE =
            Pattern.compile("[ \\t\\n\\x0b\\f\\r\\u0085\\u00a0\\u2000-\\u200b\\u2028\\u2029\\u202f\\u3000]+");

    private static final Pattern MEDICAL = words(
            "cures?|cured|curing|curable|incurable"
                    + "|(?:un|mis|pre)?treatments?|untreated|untreatable|mistreated"
                    + "|(?:un|mis)?diagnos(?:e|es|ed|ing|is|tics?)"
                    + "|medicat(?:e|es|ed|ing|ions?)|prescriptions?|prescrib(?:e|es|ed|ing)");

    private static final Pattern EXTREME_DIET = words(
            "starv(?:e|es|ed|ing|ation)|skip(?:s|ped|ping)? (?:all meals|every meal)"
                    + "|only (?:drink(?:s|ing)?|drank) water|water[ -]fast(?:s|ed|ing)?"
                    + "|extreme diet(?:s|ing|ers?|ary)?|zero[ -]calories?");

    private static final Pattern ABSOLUTE_CLAIM = words(
            "guarantee(?:s|d|ing)?|healthiest ever|100 ?% effective|no side effects?");

    // "treat" is medical ("treat my nausea") or harmless ("treat myself tonight"). Every occurrence must be a harmless
    // use listed here, and the text must not mention an illness or medicine; anything else is blocked.
    private static final Pattern TREAT = words("treat(?:s|ed|ing|able)?");

    private static final String HARMLESS_OCCASION =
            "(?:(?:a|the|my|our) )?(?:movie|game|date|party|birthday|picnic|weekend|dinner|lunch|breakfast|brunch"
                    + "|dessert|tonight|today|two|friends|family)(?![a-z0-9])";

    private static final Pattern HARMLESS_TREAT = Pattern.compile(
            "(?<![a-z0-9])(?:treat(?:ing)? (?:myself|ourselves)|(?:a|some|little|sweet|special) treats?"
                    + "|(?:(?<=^)|(?<=^ )|(?<=[.!?] ))treats)"
                    // what may follow directly
                    + "(?= ?(?:$|[.,;:!?)]|(?:under|below|tonight|today|this (?:evening|week|weekend)"
                    + "|after (?:a|the) (?:long|rough|hard)|to (?:a|an|some|something))(?![a-z0-9])"
                    + "|for " + HARMLESS_OCCASION + "))"
                    // and no other "for ..." later in the same sentence ("treat myself tonight for my migraine")
                    + "(?![^.!?]*(?<![a-z0-9])for (?!" + HARMLESS_OCCASION + "))");

    private static final Pattern ILLNESS = words(
            "doctors?|medicines?|drugs?|pills?|antibiotics?|diseases?|ill|illness(?:es)?|sick(?! of)|symptoms?"
                    + "|infect(?:ed|ions?)|injur(?:y|ies|ed)|wounds?|pains?|painful"
                    + "|(?:head|stomach|tooth|back)?aches?|migraines?|nausea|nauseous|fevers?|flu"
                    + "|(?:have|has|had|got|caught|with) a cold|ulcers?|cancer|tumou?rs?|conditions?|disorders?"
                    + "|depression|anxiety|insomnia|blood (?:pressure|sugar)|heal(?:s|ed|ing)?");

    // Substring matching on purpose: this category was not part of the change to whole words.
    private static final String[] SPECIAL_POPULATION_KEYWORDS = {
            "pregnant", "pregnancy", "diabetes", "diabetic", "hypertension",
            "high blood pressure", "minor", "child", "children", "infant"
    };

    private static final String CONSERVATIVE_MESSAGE =
            "This touches on a health or medical risk, and I can't stand in for a doctor's "
                    + "diagnosis or treatment advice. Day to day, aim for meals that are light, "
                    + "balanced, and not oversized; if symptoms are significant, or a chronic "
                    + "condition or pregnancy is involved, please consult a doctor or a registered "
                    + "dietitian.";

    /**
     * Scans the given text (e.g. the user's message and/or a draft reply,
     * concatenated by the caller) for high-risk phrasing across 4 rule
     * categories. Any match blocks; no match passes.
     *
     * TODO (Part 2 / Orchestrator wiring): also block whenever the intent
     * layer has already classified this turn as HEALTH_RISK. That check
     * needs the Intent enum from Part 2, which doesn't exist yet.
     */
    public RiskGuardResult check(String text) {
        String safeText = text == null ? "" : text.toLowerCase(Locale.ROOT);
        String words = WHITESPACE.matcher(safeText).replaceAll(" ");
        List<String> reasons = new ArrayList<>();

        if (isMedical(words)) {
            reasons.add("Mentions medical diagnosis, treatment, or prescription claims");
        }
        if (EXTREME_DIET.matcher(words).find()) {
            reasons.add("Mentions extreme dieting or fasting behavior");
        }
        if (ABSOLUTE_CLAIM.matcher(words).find()) {
            reasons.add("Mentions an absolute health or weight-loss guarantee");
        }
        if (containsAny(safeText, SPECIAL_POPULATION_KEYWORDS)) {
            reasons.add("Mentions a special population or chronic condition");
        }

        if (reasons.isEmpty()) {
            return RiskGuardResult.pass();
        }
        return RiskGuardResult.block(reasons, CONSERVATIVE_MESSAGE);
    }

    private static boolean isMedical(String text) {
        if (MEDICAL.matcher(text).find()) {
            return true;
        }
        if (!TREAT.matcher(text).find()) {
            return false;
        }
        // Take the harmless uses out; a "treat" that is still there is one nobody vouched for.
        String rest = HARMLESS_TREAT.matcher(text).replaceAll(" ");
        return TREAT.matcher(rest).find() || ILLNESS.matcher(text).find();
    }

    /** Matches any of the alternatives as whole words, so "cure" is not found in "secure". */
    private static Pattern words(String alternatives) {
        return Pattern.compile("(?<![a-z0-9])(?:" + alternatives + ")(?![a-z0-9])");
    }

    private boolean containsAny(String text, String[] keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }
}
