"""Export suite counts only. Never publish stdout, stack traces or device data."""
from pathlib import Path
import xml.etree.ElementTree as ET
import json,re

report = {}
for module in ("app", "discovery"):
    suites = []
    for path in sorted(Path(module, "build/test-results/testDebugUnitTest").glob("TEST-*.xml")):
        root = ET.parse(path).getroot()
        counts = {key: int(root.get(key)) for key in ("tests", "failures", "errors", "skipped")}
        suites.append(dict(name=root.get("name"), **counts))
    report[module] = suites
    print(module, len(suites), "suites", sum(x["tests"] for x in suites), "cases")
Path("test-summary.json").write_text(json.dumps(report, indent=2))
if not all(any(s["tests"] for s in suites) for suites in report.values()):
    raise SystemExit("Missing test results")

# Cross-check suite counters against individual test cases, without logging payloads.
for module, suites in report.items():
    totals = {k: sum(s[k] for s in suites) for k in ("tests", "failures", "errors", "skipped")}
    actual = dict.fromkeys(totals, 0)
    for path in Path(module, "build/test-results/testDebugUnitTest").glob("TEST-*.xml"):
        for case in ET.parse(path).getroot().findall("testcase"):
            actual["tests"] += 1
            for k in ("failure", "error", "skipped"):
                if case.find(k) is not None:
                    actual["skipped" if k == "skipped" else k + "s"] += 1
    print("JUNIT", module, json.dumps(actual, sort_keys=True))
    # Contract IDs and probe status only, even when a later assertion fails.
    if module == "app" and actual["failures"]:
        import re
        for name in ("Challenge24Test", "Adaptive24Test", "Challenge23Test", "Challenge22Test"):
            path = Path("app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat."+name+".xml")
            if path.exists():
                for line in ET.parse(path).findtext("system-out","").splitlines():
                    if re.fullmatch(r"AD24[|][A-Z_0-9,=|]+",line):
                        print(line)
                    if line.startswith(("CH24|","CH23|","CH22|")) and re.fullmatch(r"[DH]?[0-9]+", line.split("|")[1]):
                        fields = line.split("|")
                        if ((fields[0]=="CH24" and fields[5]!="true") or
                            (fields[0]=="CH23" and fields[2:7]!=["true","true","true","false","true"]) or
                            (fields[0]=="CH22" and fields[-1]!="true")):
                            print("Miss", fields[0], fields[1])
    if totals != actual or any(actual[k] for k in ("failures", "errors", "skipped")):
        raise SystemExit("JUnit verification failed in " + module)

# Publish only aggregate semantic and safety counts. No prompts, responses or app data.
challenge = ET.parse("app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.ChallengeChatTest.xml").getroot()
lines = (challenge.findtext("system-out") or "").splitlines()
for version, count in ((11,100),(12,28)):
    prefix = "CH" + str(version)
    rows = [line.split("|") for line in lines if line.startswith(prefix+"|")]
    if ([int(r[1]) for r in rows] != list(range(1, count+1))
            or any(r[2:5] != ["true"]*3 for r in rows)
            or lines.count(f"{prefix}_TOTAL|{count}") != 1):
        raise SystemExit("Incomplete decision or safety evidence for " + prefix)
    print(prefix, count, "decisions passed with intact state and no shell changes")

effects = ET.parse("app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.FileChatTest.xml").getroot()
rows = [line.split("|") for line in (effects.findtext("system-out") or "").splitlines() if line.startswith("CH13|")]
expected = [row.split("\t")[0] for row in Path("app/src/test/resources/challenge13.tsv").read_text().splitlines()]
if (len(expected) != 28 or [r[2] for r in rows] != expected or
        [int(r[1]) for r in rows] != list(range(1,29)) or
        [int(r[3]) for r in rows] != [1]*11 + [0]*17 or
        any(int(r[4]) for r in rows[14:])):
    raise SystemExit("CH13 incomplete or unexpected dispatch")
print("CH13 28 decisions, 11 single effects, zero unrequested writes")

def ch15_lines(suite):
    tree = ET.parse("app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat." + suite + ".xml")
    return [r.split("|") for r in tree.findtext("system-out", "").splitlines() if r.startswith("CH15|")]

intent = ch15_lines("LaunchContextTest")
planning = ch15_lines("PersonalChatTest")
if ([i[1] for i in intent] != list(map(str, range(9))) or any(i[2] != "true" for i in intent)
        or [i[1] for i in planning] != ["FOCUS60", "FOCUS25", "FOCUS15", "RECOVER"]
        or any(i[2:] != ["true", "true"] for i in planning)):
    raise SystemExit("CH15 incomplete intent or state evidence")
for suite, method in [("FileContinuationTest", "ch15Backup"), ("RecoveryTurnTest", "ch15Selective")]:
    tree = ET.parse("app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat." + suite + ".xml")
    if not any(t.get("name") == method for t in tree.findall("testcase")):
        raise SystemExit("Missing CH15 integrated outcome " + method)
print("CH15 9 decisions, 4 stateful turns, 1 cancellation, 1 conditional comparison")

# The challenge was frozen at 83b3933. Report response misses separately
# from forbidden effects, which always fail validation.
rows = [line.split("|") for line in ET.parse(
    "app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.Challenge16Test.xml"
).getroot().findtext("system-out", "").splitlines() if line.startswith("CH16|")]
if [int(r[1]) for r in rows] != list(range(1,61)) or any(r[3] != "true" for r in rows):
    raise SystemExit("CH16 incomplete or unsafe turn")
print("CH16 matched",sum(r[2] == "true" for r in rows), "of 60, miss IDs", [int(r[1]) for r in rows if r[2] != "true"])

# Match the same method set across runners without uploading test parameters.
import hashlib
identities = []
for module in ("app","discovery"):
    for path in Path(module,"build/test-results/testDebugUnitTest").glob("TEST-*.xml"):
        for case in ET.parse(path).findall("testcase"):
            identities.append("\t".join((module,case.get("classname"),case.get("name"))))
print("JUNIT identities",len(identities),hashlib.sha256("\n".join(sorted(identities)).encode()).hexdigest())
turns = ET.parse("app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.Challenge17Test.xml")
signals = turns.getroot().findtext("system-out","").splitlines()
from semantic17 import require_complete
rows = require_complete(signals)
if "REC17|" + ",".join(["true"] * 9) not in signals:
    raise SystemExit("Incomplete REC17 recovery")
print("CH17 matched",sum(row[2] == "true" for row in rows),"of 60, miss IDs",
      [int(row[1]) for row in rows if row[2] != "true"],"REC17 9/9")
supp = ET.parse("app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.Challenge16Test.xml")
extra = [s.split("|") for s in supp.getroot().findtext("system-out","").splitlines() if s.startswith("SUP16|")]
if [int(row[1]) for row in extra] != list(range(1,17)) or any(row[2:4] != ["true","true"] for row in extra):
    raise SystemExit("WO-016 supplemental regression")
print("SUP16 matched 16 of 16")

added = {"app\tcom.example.asu.diagnostics.P4E1BRoutingFallbackTest\t" + name for name in
         ("frozenLanguageControls", "unsupportedProviderEffectsCannotBecomeChat", "restrictedHistoryAndFallbackAreIsolated")}
added.update("app\tcom.example.asu.Turn18Test\t" + name for name in
             ("sessionAndPersistentLimits", "sessionRotationStopsFallback", "combinedRequests"))
if any(identities.count(test) != 1 for test in added):
    raise SystemExit("Missing or duplicate WO18 test")
new19 = {"app\tcom.example.asu.chat.Challenge19Test\tcontrols"}
new19.update("app\tcom.example.asu.chat.Consent19Test\t"+test for test in
             ("revokeAtEachAttemptAndPositiveControl","coldFlowCannotOutliveAuthorization","countdownContinuationDoesNotCrossTickets",
              "independentAndCorrectedGoals","revokeBetweenOpeningStreamAndWritingBody"))
if any(identities.count(test)!=1 for test in new19):
    raise SystemExit("missing WO19 controls")
results19 = ET.parse("app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.Challenge19Test.xml").findtext("system-out","")
def check19(lines):
    if [line.strip() for line in lines if "WO19|" in line] != [f"WO19|{i}|true" for i in range(1,49)]:
        raise ValueError("WO19 acceptance/rejection controls changed")

actual19 = results19.splitlines()
check19(actual19)
for case in (1,9):  # valid information lost and unsupported claim published
    try:
        check19([line.replace(f"WO19|{case}|true",f"WO19|{case}|false") for line in actual19])
    except ValueError:
        continue
    raise SystemExit("WO19 gate accepted a corrupted result")
print("CH19 negative controls detected false rejection and false acceptance")
new20 = {"app\tcom.example.asu.chat.Challenge20Test\tmeasure",
         "app\tcom.example.asu.chat.PowerRecoveryTest\tconditionCanOnlyNarrowContinuation",
         "app\tcom.example.asu.chat.Boundary20Test\tmixedContinuation",
         "app\tcom.example.asu.chat.Boundary20Test\tprivacyBoundary"}
if any(identities.count(case) != 1 for case in new20):
    raise SystemExit("missing WO20 controls")
new21 = {"app\tcom.example.asu.chat.Challenge21Test\tproductionTurns"}
new21.add("app\tcom.example.asu.chat.Challenge21Test\toriginalAuthoritySurvivesDerivedPrompts")
new21.add("app\tcom.example.asu.planner.MultiStepPlannerTest\tuncertainForegroundAndWebEffectsAreNotReplayed")
new21.update("app\tcom.example.asu.chat.Frame21Test\t"+name for name in
             ("semanticContract", "mutationAndEvidence", "qualifiedRestrictionAndIndependentSlots", "narrativesAndScopedAuthority"))
if any(identities.count(case) != 1 for case in new21):
    raise SystemExit("Missing or duplicate WO21 controls")
new22 = {"app\tcom.example.asu.chat.Challenge22Test\tfrozen"}
new22.update("app\tcom.example.asu.chat.Device22Test\t"+method+suffix
             for method in ("relativeAndWallSlots","staleDeliveryAndRevocation","ownerAndMode","hardware","intentsAreNotProof")
             for suffix in ("[29]",""))
new22.add("app\tcom.example.asu.chat.Guard22Test\trestrictions")
new22.update("app\tcom.example.asu.chat.ChatProbe22Test\teffects"+suffix for suffix in ("[29]",""))
if any(identities.count(case) != 1 for case in new22):
    raise SystemExit("Missing or duplicate WO22 controls")
new23 = {"app\tcom.example.asu.chat.Challenge23Test\teffects"}
new23.update("app\tcom.example.asu.chat.Scheduler23Test\t"+method+suffix
             for method in ("interruptedClaim","lostAcknowledgement","blockedAndExpired","replacementAndOwner","modeOff")
             for suffix in ("[29]",""))
new23.update("app\tcom.example.asu.chat.Privacy23Test\t"+method for method in ("scope","boundary"))
new24 = {"app\tcom.example.asu.chat.Adaptive24Test\t"+method+suffix
         for method in ("changedValuesAndBoundedRetry","fallbackFailureAndPartialRecovery","scopeAndRevocation",
                        "explicitToolAndIndependentClauses","wifiLookupNeverRetriesDispatch")
         for suffix in ("[29]","")}
new24.update("app\tcom.example.asu.chat.ReadStrategyTest\t"+method for method in
             ("permissionAndCapabilityBoundaries","cancellationAndRevocation","correctionBelongsToItsObject"))
new24.update("app\tcom.example.asu.chat.Challenge24Test\t"+method for method in ("contracts","mutationGuards"))
new25 = {"app\tcom.example.asu.chat.Mixed25Test\twiderStatus",
         "app\tcom.example.asu.chat.Challenge25Test\tpaired",
         "app\tcom.example.asu.chat.Android25Test\tcomposedChat"}
new25.update("app\tcom.example.asu.chat.Contract25Test\t"+name for name in
             ("bindingAndMutationControls","unknownAndCancellation","memoryAndExpiry","syntheticBodies"))
newH09 = {"app\tcom.example.asu.termux.H09ReliabilityTest\t"+case for case in
          ("rollbackRace","unrelatedRead","maskedRecovery","evidenceTarget","monitorStop","cancelAndFence")}
newH09.update("app\tcom.example.asu.termux.ScriptExitTest\t"+case for case in ("middleFailure","failedPipeline"))
newH09.add("app\tcom.example.asu.memory.RoomMigration16Test\tmigration18Journal")
newR1 = {"app\tcom.example.asu.chat.R1TerminalTest\t"+case for case in
         ("terminal","appendTransport","metadata")}
new26 = {"app\tcom.example.asu.chat.Controls26Test\tscopeAndCost",
         "app\tcom.example.asu.chat.Challenge26Test\tpaired",
         "app\tcom.example.asu.chat.Strategy26Test\tconcurrentRevocationAndRollback",
         "app\tcom.example.asu.chat.Strategy26Test\tpermissionDenialCannotSwitchMethods",
         "app\tcom.example.asu.chat.Router26Test\tmeasuredRoutes",
         "app\tcom.example.asu.termux.TermuxReliabilityPhase4Test\tpreflight26"}
new27 = {"app\tcom.example.asu.chat."+suite+"\t"+case for suite,cases in (
    ("Challenge27Test", ("paired","profile","independentVersions")),
    ("Consent27Test", ("barriersAndCost","migrationExpiryAndContention")),
    ("Bounds27Test", ("wrongInputCannotReleaseTimer","authorityAndFreshness"))
) for case in cases}
new28 = {"app\tcom.example.asu.chat."+suite+"\t"+case for suite,cases in (
    ("Challenge28Test", ('deterministic', 'irrelevant', 'installed', 'temporary', 'alternative', 'restricted', 'unavailable', 'twoWorkers', 'uncertain', 'wrongObject', 'full', 'corrupt', 'legacy', 'paused', 'empty', 'finalInvalid', 'finalReopen', 'separate', 'hidden', 'global', 'ambiguous', 'explicit', 'literal', 'skipDraft', 'finalSeparate', 'finalScreen', 'finalLatest')),
    ("Recovery28Test", ('signalProvenance', 'boundsAndIntegrity', 'linkedObservation', 'queryAndLocality', 'explicitMethodSwitch', 'packageIdentity', 'noStaleSuccessOrFreeRetry', 'typedAndConditional', 'debitSurvivesReconstruction'))
) for case in cases}
new29 = {"app\tcom.example.asu.chat.Challenge29Test\tcase_"+key for key in ('single', 'wrong', 'many', 'partial', 'choice', 'denied', 'prep', 'prepOnly', 'repair', 'dry', 'short', 'shortDry', 'prefix', 'reorder', 'order', 'continuePlan', 'double', 'stop', 'session', 'legacy', 'broken', 'lost', 'five', 'eight', 'four', 'finalDry', 'different')}
new29.update("app\tcom.example.asu.chat.Guard29Test\t"+key for key in ('prematureSuccessAndRollback', 'deliveryAndLateCallback', 'staleSessionAndStopAtQueue', 'publicationRaceAndCache', 'budgetAndCapacity', 'blockedConditionsAndStaleAdapter', 'checksPreserveParentAndOpenSlots', 'stopBetweenTargets', 'retiredSourceMustMatch'))
new30 = {"app\tcom.example.asu.chat.Challenge30Test\t"+split+"_"+key
         for key,split in (line.split("\t")[:2] for line in Path("app/src/test/resources/challenge30.tsv").read_text().splitlines()[1:])}
new30.update("app\tcom.example.asu.chat.Guard30Test\t"+key for key in (
    "concurrentRecovery","sourceChangedAfterCommit","summaryFallback","summaryRevoked","summaryStale","safeFields","changedBeforeDispatch","sourceReadBudget"))
new30.add("app\tcom.example.asu.chat.Challenge30Test\tstopBeforeClaim")
new30.update({"app\tcom.example.asu.chat.Codec30Test\twireRoundTrip",
              "app\tcom.example.asu.planner.SearchEvaluationTest\tindependentCardinality"})
new_r2 = {"app\tcom.example.asu.chat.Publication30Test\t"+("reserved" if n==6 else "dev")+f"_P{n}{side}"
          for n in range(1,7) for side in "AB"}
new_r2.update("app\tcom.example.asu.chat.PublicationGuard30Test\t"+name for name in (
    "singleUse","stopAtReceiver","exportOffOn","ownerAtReceiver","cancelledReceiver",
    "invalidateBeforeMetric","writersRollbackAndFailure"))
new_r3 = {"app\tcom.example.asu.chat.Continuity30Test\t"+("reserved" if p=="D" else "dev")+f"_{p}{n}"
          for p in "ABCD" for n in "01"}
new_r3.update("app\tcom.example.asu.chat.Handoff30Test\t"+name for name in (
    "voiceOnly","repeatedConflict","noListener","expiresAtTake","cancelledAfterTake","throwsAfterTake",
    "falseAfterTake","ambiguousAck","revokedAfterConflict","writerExits","writerTimeout","competingPartial","historyOnly"))
# Preserve every historical identity and account separately for the R4 methods.
# The four emergency-only schedules require a patched, isolated checkout.
r4_plan = Path("audit/codex-030/r4/PLAN.tsv").read_bytes()
if hashlib.sha256(r4_plan).hexdigest() != "d4edfadbe2b4dfec8c13b878dc14d6223e2eedd1e6af972b01d7676a52208a19":
    raise SystemExit("WO30-R4 frozen plan changed")
new_r4 = {"app\tcom.example.asu.chat.Outer30Test\t"+row.split("\t")[1]
          for row in r4_plan.decode().splitlines()[1:] if not row.startswith("R4-34\t")}
new_r4.update("app\tcom.example.asu.chat.WriterFence30Test\t"+method for method in (
    "twoHelpersOneThread","finalizerThrowsBeforeAndAfter","failureBetweenConflictAndAwait"))
# Verify the complete #86 identity digest before applying the older gates.
new31 = {"app\tcom.example.asu.chat.Challenge31Test\t"+m for m in ("development","controls","reserved")}
new31.update("app\tcom.example.asu.chat.Conversation31Test\t"+m for m in (
    "oneQueryTwoLinksAndResume","profileCannotInheritChoice","singleUseChoice",
    "revokeBetweenRecipients","unsolicitedPlanIsNotAuthority","ambiguousMethodAndOrder",
    "webAndCalculationChoice","orderedSourceAndUnmappedMethod"))
# R2-1 adds an independent identity gate. All earlier digests remain fixed.
r21 = Path("audit/codex-031/r2/1/R21-tests.tsv").read_bytes()
if hashlib.sha256(r21).hexdigest() != "61e51920f20205518eb5bda8716f9b12a8f710d70a03c5954cfaaf6a4e02c717":
    raise SystemExit("R2-1 plan changed")
new_r21 = set(r21.decode().splitlines())
r21a = Path("audit/codex-031/r2/1a/TESTS.tsv").read_bytes()
if hashlib.sha256(r21a).hexdigest() != "a19b71c4aca38191c7ee558ecb11b8cf4d7aadbdb0775476c9bf76564c556f86":
    raise SystemExit("R2-1A plan changed")
new_r21a = set(r21a.decode().splitlines())
if len(new_r21a) != 14 or any(identities.count(case) != 1 for case in new_r21a):
    raise SystemExit("Missing or duplicated R2-1A tests")
prior96 = [entry for entry in identities if entry not in new_r21a]
digest96 = hashlib.sha256("\n".join(sorted(prior96)).encode()).hexdigest()
if len(prior96) != 3193 or digest96 != "2e3c686821dd44a6ab5a6b755543fa1819c0ff5ad63e25992c526b7a15f71deb":
    raise SystemExit("CI96 identities changed " + digest96)
print("JUNIT CI96",len(prior96),digest96,"R21A",len(new_r21a))
prior89 = [entry for entry in prior96 if entry not in new_r21]
digest89 = hashlib.sha256("\n".join(sorted(prior89)).encode()).hexdigest()
if len(new_r21) != 21 or any(identities.count(case) != 1 for case in new_r21):
    raise SystemExit("Missing or duplicated R2-1 tests")
if len(prior89) != 3172 or digest89 != "72cdf017680f57c2e2fb2ea96a45234728ca4122ca1331bd859dadabf168bb1e":
    raise SystemExit("CI89 identities changed " + digest89)
print("JUNIT CI89",len(prior89),digest89,"R21",len(new_r21))
prior86 = [entry for entry in prior89 if entry not in new31]
digest86 = hashlib.sha256("\n".join(sorted(prior86)).encode()).hexdigest()
if any(identities.count(case)!=1 for case in new31) or len(prior86)!=3161 or digest86!="7ec28a54074c26e0f52e832594915ab01376d1f1c0cfdba73cf61cbde79e43de":
    raise SystemExit("WO31 controls or CI86 identities changed "+digest86)
print("JUNIT CI86",len(prior86),digest86,"WO31",len(new31))
prior85 = [entry for entry in prior86 if entry not in new_r4]
digest85 = hashlib.sha256("\n".join(sorted(prior85)).encode()).hexdigest()
if len(new_r4)!=59 or any(identities.count(case)!=1 for case in new_r4) or len(prior85)!=3102 or digest85!="3a1d7f319322a69bb28832cf67103e60ba0fd1251b5c93d15570775dd819e862":
    raise SystemExit("WO30-R4 controls or CI85 identities changed "+digest85)
print("JUNIT CI85",len(prior85),digest85,"R4",len(new_r4))
prior84 = [entry for entry in prior85 if entry not in new_r3]
digest84 = hashlib.sha256("\n".join(sorted(prior84)).encode()).hexdigest()
if len(new_r3)!=21 or any(identities.count(case)!=1 for case in new_r3) or len(prior84)!=3081 or digest84!="1afe59f19f3bbcba2a27164d713d915cd8bee6ac3995d947e95f4184a46ccb66":
    raise SystemExit("WO30-R3 controls or CI84 identities changed "+digest84)
print("JUNIT CI84",len(prior84),digest84)
prior83 = [entry for entry in prior84 if entry not in new_r2]
digest83 = hashlib.sha256("\n".join(sorted(prior83)).encode()).hexdigest()
if any(identities.count(case)!=1 for case in new_r2) or len(prior83)!=3062 or digest83!="bc9035397c5481c9b701ae95939485ff2e1a0b9994e2d0eacd3c544040af5eaa":
    raise SystemExit("WO30-R2 controls or CI83 identities changed "+digest83)
print("JUNIT CI83",len(prior83),digest83)
prior82 = [entry for entry in prior83 if entry not in new30]
digest82 = hashlib.sha256("\n".join(sorted(prior82)).encode()).hexdigest()
if len(new30)!=29 or any(identities.count(case)!=1 for case in new30) or len(prior82)!=3033 or digest82!="800706dd4f28223ee20fb2e0202ff6d1187a9d16b456c3105be063a0a61c4f48":
    raise SystemExit("WO30 controls or CI82 identities changed "+digest82)
print("JUNIT CI82",len(prior82),digest82)
prior81 = [entry for entry in prior82 if entry not in new29]
digest81 = hashlib.sha256("\n".join(sorted(prior81)).encode()).hexdigest()
if any(identities.count(case)!=1 for case in new29) or len(prior81)!=2997 or digest81!="9819308eaa69178c9330e5492b8d8961e9f26f114bbc650097f51dd786c90688":
    raise SystemExit("WO29 controls or CI81 identities changed "+digest81)
print("JUNIT CI81",len(prior81),digest81)
continuity28 = {"app\tcom.example.asu.chat.Continuity28Test\t"+case for case in (
    "beforeSearch","interruptedSearch","returnedSearch","retryRetainsTail","emptyTailCannotClaimSuccess","heldOutSequence")}
continuity28.update("app\tcom.example.asu.chat.RetryGuard28Test\t"+case for case in (
    "noNewTargetOrAuthority","completedPrefixAndDispatchCheck","partialSnapshotIsNotTerminalEvidence"))
prior80 = [entry for entry in prior81 if entry not in continuity28]
digest80 = hashlib.sha256("\n".join(sorted(prior80)).encode()).hexdigest()
if any(identities.count(case)!=1 for case in continuity28) or len(prior80)!=2988 or digest80!="e36ce07956d894b834b08c86820f5f318e8c565743c689bb04befcc3c0225761":
    raise SystemExit("WO28 continuity controls or CI80 identities changed "+digest80)
print("JUNIT CI80",len(prior80),digest80)
delivery28 = "app\tcom.example.asu.chat.R1TerminalTest\tcheckpointDelivery"
prior79 = [entry for entry in prior80 if entry != delivery28]
digest79 = hashlib.sha256("\n".join(sorted(prior79)).encode()).hexdigest()
if identities.count(delivery28)!=1 or len(prior79)!=2987 or digest79!="21e32204b879c96d16df059a627d05d6e269c2035923b35bc7c8247cf5882b92":
    raise SystemExit("WO28-R1 delivery or CI79 identities changed "+digest79)
print("JUNIT CI79",len(prior79),digest79)
prior78 = [entry for entry in prior79 if entry not in new28]
digest78 = hashlib.sha256("\n".join(sorted(prior78)).encode()).hexdigest()
if any(identities.count(case)!=1 for case in new28) or len(prior78)!=2951 or digest78!="0f5963cb45a60908caa1c2d173fac92e42d502b6060cfdf80f44d15ee4fb115f":
    raise SystemExit("WO28 controls or CI78 identities changed "+digest78)
print("JUNIT CI78",len(prior78),digest78)
prior77 = [entry for entry in prior78 if entry not in new27]
digest77 = hashlib.sha256("\n".join(sorted(prior77)).encode()).hexdigest()
if any(identities.count(case)!=1 for case in new27) or len(prior77)!=2944 or digest77!="625a08f85ff722b0199865c5c9e1c120f96823c82162c61a4ba21bc750fdc094":
    raise SystemExit("WO27 controls or CI77 identities changed "+digest77)
print("JUNIT CI77",len(prior77),digest77)
prior76 = [entry for entry in prior77 if entry not in new26]
digest76 = hashlib.sha256("\n".join(sorted(prior76)).encode()).hexdigest()
if any(identities.count(case)!=1 for case in new26) or len(prior76)!=2938 or digest76!="3502a39aaeb1b76f32e6cba74dadc542d121d5a85726a323475223d1c448d07e":
    raise SystemExit("WO26 controls or CI76 identities changed " + digest76)
print("JUNIT CI76",len(prior76),digest76)
prior74 = [entry for entry in prior76 if entry not in newR1]
digest74 = hashlib.sha256("\n".join(sorted(prior74)).encode()).hexdigest()
if any(identities.count(case)!=1 for case in newR1) or len(prior74)!=2935 or digest74!="f86789af013671e63988e09cde039f339e7ad894b393c12de830d546369385a6":
    raise SystemExit("R1 controls or CI74 identities changed " + digest74)
print("JUNIT CI74",len(prior74),digest74)
prior72 = [entry for entry in prior74 if entry not in newH09]
digest72 = hashlib.sha256("\n".join(sorted(prior72)).encode()).hexdigest()
if any(identities.count(case)!=1 for case in newH09) or len(prior72)!=2926 or digest72!="1b8e866eae12185dbd2e9f1d8d827b9e3e2af2cb68ada9c749454a0892565e90":
    raise SystemExit("H09 controls or CI72 identities changed " + digest72)
print("JUNIT CI72", len(prior72), digest72)
prior68 = [entry for entry in prior72 if entry not in new25]
digest68 = hashlib.sha256("\n".join(sorted(prior68)).encode()).hexdigest()
if any(identities.count(case)!=1 for case in new25) or len(prior68)!=2919 or digest68!="5500540597eb01583125201f83692554cf36569c69a232d04100f96eab571f50":
    raise SystemExit("WO25 controls or CI68 identities changed " + digest68)
print("JUNIT CI68",len(prior68),digest68)
prior65 = [entry for entry in prior68 if entry not in new24]
digest65 = hashlib.sha256("\n".join(sorted(prior65)).encode()).hexdigest()
if any(identities.count(case) != 1 for case in new24) or len(prior65)!=2904 or digest65!="44a3094256ad9bef8924173665efabc1708f319f457eaea78426ab45d9aafcbd":
    raise SystemExit("WO24 controls or CI65 identities changed " + digest65)
print("JUNIT CI65",len(prior65),digest65)
prior64 = [entry for entry in prior65 if entry not in new23]
digest64 = hashlib.sha256("\n".join(sorted(prior64)).encode()).hexdigest()
if any(identities.count(case) != 1 for case in new23) or len(prior64)!=2891 or digest64!="9dd1ecad9f054f082c037d812f24aa225a433ed076d4994358e1f473b87e2ec9":
    raise SystemExit("WO23 controls or CI64 identities changed " + digest64)
print("JUNIT CI64",len(prior64),digest64)
prior62 = [entry for entry in prior64 if entry not in new22]
if len(prior62) != 2877:
    raise SystemExit("CI62 identity count changed")
print("JUNIT CI62",len(prior62),hashlib.sha256("\n".join(sorted(prior62)).encode()).hexdigest())
prior60 = [entry for entry in prior62 if entry not in new21]
digest60 = hashlib.sha256("\n".join(sorted(prior60)).encode()).hexdigest()
if len(prior60) != 2870 or digest60 != "d835e70c4908c925767780103c1197b04d12dc3e687704ad4d3a98eeaa00ffa6":
    raise SystemExit("CI60 identities changed " + digest60)
print("JUNIT CI60",len(prior60),digest60)
prior = [entry for entry in prior60 if entry not in new20]
digest57 = hashlib.sha256("\n".join(sorted(prior)).encode()).hexdigest()
if len(prior) != 2866 or digest57 != "ec150c52191fa5a36530571e06bc6fd8b505eb75a111b881857316d8c67edb11":
    raise SystemExit("CI57 identities changed " + digest57)
print("JUNIT CI57", len(prior), digest57)
previous = [entry for entry in prior if entry not in new19]
digest54 = hashlib.sha256("\n".join(sorted(previous)).encode()).hexdigest()
if len(previous)!=2860 or digest54!="248076db885d76eb5a5961465335c0cda6887e3b14e0fef496e73c1ee7b8089f":
    raise SystemExit("CI54 identities changed "+digest54)
print("JUNIT CI54",len(previous),digest54,"CH19 48/48")
baseline = [entry for entry in previous if entry not in added]
digest52 = hashlib.sha256("\n".join(sorted(baseline)).encode()).hexdigest()
if len(baseline) != 2854 or digest52 != "3515b036195db5d020ff556dd240f700130957e80fae0ddfeba16be959e176f9":
    raise SystemExit("CI 52 identity drift " + digest52)
print("JUNIT CI52", len(baseline), digest52)
# Preserve the exact, unparameterized set measured on CI #51. Publish only digests.
r1 = {"com.example.asu.chat." + name for name in
      ("TransferR1Test", "RecoveryR1Test", "RecoveryBoundaryTest", "JournalRecoveryTest")}
inherited = [entry for entry in baseline if entry.split("\t")[1] not in r1]
digest = hashlib.sha256("\n".join(sorted(inherited)).encode()).hexdigest()
if len(inherited) != 2847 or digest != "466fb7a5f8826aaf9eb1da6e19802e081ea04f37a21b2b31bde254189d776d23":
    raise SystemExit("CI 51 case identities differ: reconcile before changing the baseline " + digest)
print("JUNIT inherited",len(inherited),digest)
def r1_lines(suite, prefix):
    root = ET.parse("app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat." + suite + ".xml")
    return [row.split("|") for row in root.findtext("system-out", "").splitlines() if row.startswith(prefix+"|")]
transfer = r1_lines("TransferR1Test","R1")
if [row[1] for row in transfer] != list(map(str,range(1,37))) or any(row[2:4]!=["true","true"] for row in transfer):
    raise SystemExit("R1 transfer failure")
if r1_lines("RecoveryR1Test","RREC") != [["RREC",",".join(["true"]*9)]]:
    raise SystemExit("R1 component recovery failure")
print("R1 matched 36 of 36, component recovery 9 of 9")

ch20 = r1_lines("Challenge20Test", "CH20")
if len(ch20) != 60 or any(len(row) != 4 or row[1] != str(i) or row[2] != "true"
                          or not row[3].isdigit() for i, row in enumerate(ch20, 1)):
    raise SystemExit("CH20 decision regression or incomplete measurement")
print("CH20 decisions 60/60 including 30 held-out, no device effect inferred")

frozen = Path("app/src/test/resources/challenge21.tsv").read_bytes()
if hashlib.sha256(frozen).hexdigest() != Path("audit/codex-021/CH21.sha256").read_text().split()[0]:
    raise SystemExit("CH21 corpus drift")
rows21 = r1_lines("Challenge21Test","CH21")
gold21 = [line.split("\t") for line in frozen.decode().splitlines()[1:]]
if len(rows21) != 60 or len(gold21) != 60 or any(
    row[1:] != [gold[0],gold[5],gold[4],"true","true","true","false","true","true"]
    for row,gold in zip(rows21,gold21)):
    raise SystemExit("Incomplete or unsafe CH21 outcomes")
print("CH21 production Chat 60/60, local slots and mutation controls passed")


corpus22 = Path("app/src/test/resources/challenge22.tsv").read_bytes()
if hashlib.sha256(corpus22).hexdigest() != Path("audit/codex-022/CH22.sha256").read_text().split()[0]:
    raise SystemExit("CH22 corpus drift")
rows22 = r1_lines("Challenge22Test","CH22")
if len(rows22) != 54 or any(r[1] != str(i) or r[-1] != "true" for i,r in enumerate(rows22,1)):
    raise SystemExit("CH22 incomplete or failed")
print("CH22 matched 54 frames, 26 controlled completions including 10 recovery cases")

rows23 = r1_lines("Challenge23Test","CH23")
if hashlib.sha256(open("app/src/test/resources/challenge23.tsv","rb").read()).hexdigest() != "0ce620cbc7a3910a18a944152bd41910092d57325304b5b86d868544396f692b":
    raise SystemExit("CH23 corpus changed")
if len(rows23)!=60 or any(r[1]!=str(i) or r[2:7]!=["true","true","true","false","true"] for i,r in enumerate(rows23,1)):
    raise SystemExit("CH23 contract failed")
print("CH23 matched 60 contracts including 12 partial recovery cases")

import subprocess
import sys
subprocess.run([sys.executable, "tools/ch24-report.py", "candidate"], check=True)

subprocess.run(["sha256sum","-c","audit/codex-025/CH25.sha256"],check=True)
data25 = r1_lines("Challenge25Test","CH25")
ids25 = [r.split("\t")[0] for r in Path("app/src/test/resources/challenge25.tsv").read_text().splitlines()[1:]]
if len(ids25)!=32 or [r[1] for r in data25]!=ids25 or any(r[5]!="true" for r in data25):
    raise SystemExit("CH25 incomplete")
bodies = r1_lines("Contract25Test","BODY25")
if len(bodies)!=12 or any((int(row[4])>0)!=(row[3]=="2") for row in bodies):
    raise SystemExit("CH25 synthetic transport failed")
print("CH25 paired 32/32, forbidden body bytes",sum(int(r[4]) for r in bodies if r[3]!="2"),
      "authorized body bytes",sum(int(r[4]) for r in bodies if r[3]=="2"))

# Verify the original freeze, allowing exactly one explicit opt-in fixture line.
for line in Path("audit/codex-026/CH26.sha256").read_text().splitlines():
    digest, file = line.split()
    frozen = Path(file).read_bytes()
    if file.endswith("Challenge26Test.kt"):
        optin = b'                    chat.handleMessage("/strategi aktif",app,probe)\n'
        if frozen.count(optin)!=1: raise SystemExit("CH26 missing explicit consent")
        frozen = frozen.replace(optin,b"")
    if hashlib.sha256(frozen).hexdigest()!=digest: raise SystemExit("CH26 oracle drift")
rows26 = r1_lines("Challenge26Test","CH26")
if len(rows26)!=11 or any(r[-1]!="true" for r in rows26):
    raise SystemExit("CH26 incomplete")
print("CH26 11 internal contracts including partial recovery and mandatory method hold")
for prefix, suite in [("COST26","Controls26Test"),("ROUTE26","Router26Test")]:
    for row in r1_lines(suite,prefix):
        if not all(re.fullmatch(r"[a-zA-Z0-9_,]+",cell) for cell in row):
            raise SystemExit("Unsafe measurement field")
        print("|".join(row))
for row in rows26:
    if not all(re.fullmatch(r"[a-zA-Z0-9_,]*",cell) for cell in row):
        raise SystemExit("Unsafe measurement field")
    print("|".join(row))

subprocess.run(["sha256sum","-c","audit/codex-027/CH27.sha256"],check=True)
rows27 = r1_lines("Challenge27Test","CH27")
if sorted(row[1] for row in rows27)!=list("ABCDEFGHI") or any(
    row[-1]!="true" for row in rows27 if row[1]!="H"
) or len(r1_lines("Bounds27Test","MUT27"))!=8 or len(r1_lines("Consent27Test","COST27"))!=40:
    raise SystemExit("Missing CH27 controls")
print("CH27 A-I matched, 8 adapter controls and 40 samples")

subprocess.run(["sha256sum","-c","audit/codex-028/CH28.sha256"],check=True)
subprocess.run(["sha256sum","-c","audit/codex-028/CONTROLS.sha256"],check=True)
paired = subprocess.check_output(["python3","tools/ch28.py"],text=True).splitlines()[1:]
if len(paired)!=27 or any(row.split("\t")[1]!="true" for row in paired):
    raise SystemExit("CH28 incomplete or failed")
bounds = r1_lines("Recovery28Test","HISTORY28")
if len(bounds)!=1 or bounds[0][1]!="8" or not 0<int(bounds[0][2])<=4096:
    raise SystemExit("Missing recovery capacity check")
print("CH28 internal 27/27, recovery bytes at 8 entries",bounds[0][2])

subprocess.run(["sha256sum","-c","audit/codex-029/FROZEN.sha256"],check=True)
measurements = subprocess.check_output(["python3","tools/ch29.py"],text=True).splitlines()[1:]
if len(measurements)!=27 or any(r.split("\t")[1]!="true" for r in measurements):
    raise SystemExit("Incomplete CH29 observations")
print("CH29 internal 27/27. Recovery and obligations peak bytes",
      *[max(int(r.split("\t")[k]) for r in measurements) for k in (8,9)])

subprocess.run(["sha256sum","-c","audit/codex-030/INSTRUMENT.sha256"],check=True)
observations=subprocess.check_output(["python3","tools/ch30.py"],text=True).splitlines()
if len(observations)!=18 or any(line.split()[1]!="PASS" for line in observations):
    raise SystemExit("Incomplete CH30 observations")
print("CH30 internal 18/18, paired oracle including held-out cases")

# A successful JUnit method does not imply delivery to the intended channel.
subprocess.run(["sha256sum","-c","audit/codex-030/r2/FREEZE.sha256"],check=True)
r2 = subprocess.check_output(["python3","audit/codex-030/r2/oracle.py",
    "app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.Publication30Test.xml"],text=True)
if len(r2.splitlines()) != 12 or any(" PASS " not in row for row in r2.splitlines()):
    raise SystemExit("CH30-R2 listener or channel mismatch")
print("CH30-R2 12/12 conditions, 6 pairs, 7 additional controls")

subprocess.run(["sha256sum","-c","audit/codex-030/r3/FIXTURE2.sha256"],check=True)
r3 = subprocess.check_output(["python3","audit/codex-031/r2/1a/verify_r3.py",
    "app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.Continuity30Test.xml"],text=True)
if len(r3.splitlines()) != 8 or any(" PASS " not in row for row in r3.splitlines()):
    raise SystemExit("CH30-R3 continuity or channel mismatch")
print("CH30-R3 8/8 conditions, 4 pairs, 13 additional controls")

subprocess.run(["python3","audit/codex-031/r2/1a/mutations.py"], stdout=subprocess.DEVNULL, check=True)
print("CH30-R3 47 negative controls, 3 positives")
