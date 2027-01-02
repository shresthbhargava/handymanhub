import { describe, expect, it } from "vitest";
import { ApiError } from "./api/errors";
import {
  addRow,
  catalogueProblemsFrom,
  codeFromName,
  existingTrade,
  moveRow,
  readRubric,
  removeRow,
  rubricChanged,
  rubricJsonOf,
  rubricProblems,
  startRubric,
  taskProblems,
  taskRequest,
  tradeProblems,
  updateRow,
  type TaskFields,
} from "./catalogue";

const RUBRIC = [
  { id: "r1", textEn: "Correct polarity", textHi: "सही ध्रुवता" },
  { id: "r2", textEn: "Neat finish", textHi: "साफ़ फिनिश" },
];
const ids = (draft: { rows: { id: string | number }[] }) => draft.rows.map((row) => row.id);

describe("readRubric", () => {
  it("keepsStringAndIntegerIdsAsTheyAre", () => {
    const json = '[{"id":1,"textEn":"a","textHi":"अ"},{"id":"seal","textEn":"b","textHi":"ब"}]';
    expect(readRubric(json)).toEqual([
      { id: 1, textEn: "a", textHi: "अ" },
      { id: "seal", textEn: "b", textHi: "ब" },
    ]);
  });

  it("toleratesNothingUsable", () => {
    for (const bad of [null, "", "not json", "{}", "[null]", '[{"id":1.5}]', '[{"id":true}]', '[{"id":""}]']) {
      expect(readRubric(bad)).toEqual([]);
    }
    expect(readRubric('[{"id":"r1"}]')).toEqual([{ id: "r1", textEn: "", textHi: "" }]);
  });
});

describe("rubric ids", () => {
  it("aNewRowTakesOneMoreThanTheHighestRNumber", () => {
    const draft = addRow(startRubric(JSON.stringify([...RUBRIC, { id: "r7", textEn: "x", textHi: "x" }])));
    expect(ids(draft)).toEqual(["r1", "r2", "r7", "r8"]);
    expect(ids(addRow(startRubric(null)))).toEqual(["r1"]);
  });

  it("otherIdsAreKeptAndDoNotCountAsRNumbers", () => {
    const json = '[{"id":12,"textEn":"a","textHi":"अ"},{"id":"seal","textEn":"b","textHi":"ब"},{"id":"r03","textEn":"c","textHi":"स"}]';
    expect(ids(addRow(startRubric(json)))).toEqual([12, "seal", "r03", "r4"]);
  });

  it("anIdIsNeverGivenOutTwiceInOneEdit", () => {
    let draft = addRow(startRubric(JSON.stringify(RUBRIC)));
    expect(ids(draft)).toEqual(["r1", "r2", "r3"]);
    draft = removeRow(draft, 2);
    draft = removeRow(draft, 1);
    draft = addRow(draft);
    expect(ids(draft)).toEqual(["r1", "r4"]);
  });

  it("reorderingMovesRowsAndKeepsTheirIds", () => {
    let draft = startRubric(JSON.stringify(RUBRIC));
    draft = moveRow(draft, 1, -1);
    expect(draft.rows).toEqual([RUBRIC[1], RUBRIC[0]]);
    // Past either end: nothing moves.
    expect(moveRow(draft, 0, -1)).toBe(draft);
    expect(moveRow(draft, 1, 1)).toBe(draft);
    expect(ids(addRow(draft))).toEqual(["r2", "r1", "r3"]);
  });

  it("editingATextKeepsTheId", () => {
    const draft = updateRow(startRubric(JSON.stringify(RUBRIC)), 0, { textHi: "ध्रुवता सही" });
    expect(draft.rows[0]).toEqual({ ...RUBRIC[0], textHi: "ध्रुवता सही" });
  });
});

describe("rubricProblems", () => {
  it("needsARowBothTextsAndUniqueIds", () => {
    expect(rubricProblems(RUBRIC)).toEqual([]);
    expect(rubricProblems([])).toEqual(["rubricEmpty"]);
    expect(rubricProblems([{ id: "r1", textEn: "x", textHi: "  " }])).toEqual(["rubricText"]);
    expect(rubricProblems([{ id: "r1", textEn: "", textHi: "क" }])).toEqual(["rubricText"]);
    // Compared as text, as the server does.
    expect(rubricProblems([{ id: 1, textEn: "a", textHi: "अ" }, { id: "1", textEn: "b", textHi: "ब" }])).toEqual([
      "rubricDuplicate",
    ]);
  });
});

describe("rubricJsonOf and rubricChanged", () => {
  it("writesThe1AArrayWithTrimmedTexts", () => {
    const rows = [{ id: 1, textEn: " a ", textHi: "अ\n" }, { id: "r2", textEn: "b", textHi: "ब" }];
    expect(JSON.parse(rubricJsonOf(rows))).toEqual([
      { id: 1, textEn: "a", textHi: "अ" },
      { id: "r2", textEn: "b", textHi: "ब" },
    ]);
  });

  it("keepsKeysItDoesNotKnowThroughAnEditedSave", () => {
    // Written through the API: the editor shows only the texts, but must not drop the rest.
    const json = '[{"id":"r1","weight":2,"textEn":"a","textHi":"अ","nos":{"pc":"PC1"}},{"id":"r2","textEn":"b","textHi":"ब"}]';
    let draft = startRubric(json);
    draft = updateRow(draft, 0, { textEn: "a, done well" });
    draft = moveRow(addRow(draft), 2, -1);
    draft = updateRow(updateRow(draft, 1, { textEn: "c" }), 1, { textHi: "स" });
    expect(JSON.parse(rubricJsonOf(draft.rows))).toEqual([
      { id: "r1", weight: 2, textEn: "a, done well", textHi: "अ", nos: { pc: "PC1" } },
      { id: "r3", textEn: "c", textHi: "स" },
      { id: "r2", textEn: "b", textHi: "ब" },
    ]);
    // Unedited, it reads as no change.
    expect(rubricChanged(readRubric(json), startRubric(json).rows)).toBe(false);
  });

  it("aChangeUndoneIsNoChange", () => {
    const initial = readRubric(JSON.stringify(RUBRIC));
    let draft = startRubric(JSON.stringify(RUBRIC));
    expect(rubricChanged(initial, draft.rows)).toBe(false);
    draft = updateRow(draft, 0, { textEn: "Polarity" });
    expect(rubricChanged(initial, draft.rows)).toBe(true);
    draft = updateRow(draft, 0, { textEn: "Correct polarity" });
    expect(rubricChanged(initial, draft.rows)).toBe(false);
    draft = moveRow(moveRow(draft, 0, 1), 1, -1);
    expect(rubricChanged(initial, draft.rows)).toBe(false);
    // A row added and removed again leaves the next id moved on, but no change.
    draft = removeRow(addRow(draft), 2);
    expect(rubricChanged(initial, draft.rows)).toBe(false);
    expect(rubricChanged(initial, moveRow(draft, 0, 1).rows)).toBe(true);
  });
});

const fields: TaskFields = {
  code: "E2E_TASK_1",
  nameEn: " Fix a tap ",
  nameHi: "नल ठीक करना",
  difficulty: "3",
  safetyCritical: false,
  nosCode: "",
};

describe("trade and task forms", () => {
  it("checksTheTradeFieldsAsTheServerDoes", () => {
    expect(tradeProblems({ code: "WIRING_2", nameEn: "Wiring", nameHi: "वायरिंग" })).toEqual([]);
    expect(tradeProblems({ code: "wiring", nameEn: " ", nameHi: "" })).toEqual(["code", "nameEn", "nameHi"]);
    expect(tradeProblems({ code: "A", nameEn: "Wiring", nameHi: "वायरिंग" })).toEqual(["code"]);
    expect(tradeProblems({ code: "A".repeat(41), nameEn: "Wiring", nameHi: "वायरिंग" })).toEqual(["code"]);
  });

  it("checksEachNameIsInItsOwnScript", () => {
    const ok = { code: "AC_REPAIR", nameEn: "AC & fridge repair", nameHi: "AC और फ्रिज मरम्मत" };
    expect(tradeProblems(ok)).toEqual([]);
    expect(tradeProblems({ ...ok, nameEn: "बढ़ई", nameHi: "Carpenter" })).toEqual(["nameEn", "nameHi"]);
    expect(tradeProblems({ ...ok, nameEn: "C", nameHi: "ब" })).toEqual(["nameEn", "nameHi"]);
    expect(tradeProblems({ ...ok, nameEn: "<b>Tiles</b>", nameHi: "टाइल<" })).toEqual(["nameEn", "nameHi"]);
    expect(tradeProblems({ ...ok, nameEn: "x".repeat(101) })).toEqual(["nameEn"]);
  });
});

describe("codeFromName", () => {
  it("makesAnUpperSnakeAsciiCode", () => {
    expect(codeFromName("Tile fitter")).toBe("TILE_FITTER");
    expect(codeFromName("  AC & fridge   repair ")).toBe("AC_FRIDGE_REPAIR");
    expect(codeFromName("Café-owner's helper")).toBe("CAFE_OWNER_S_HELPER");
  });

  it("startsWithALetterAndFitsTheColumn", () => {
    expect(codeFromName("3D printing")).toBe("T_3D_PRINTING");
    expect(codeFromName("x".repeat(60))).toBe("X".repeat(40));
    expect(codeFromName("a ".repeat(30)).length).toBeLessThanOrEqual(40);
    expect(codeFromName("a ".repeat(30)).endsWith("_")).toBe(false);
    expect(codeFromName("बढ़ई")).toBe("");
  });
});

describe("existingTrade", () => {
  const trade = { id: 4, code: "TILES", nameEn: "Tiles", nameHi: "टाइल" };

  it("readsTheTradeAConflictNames", () => {
    expect(existingTrade(new ApiError(409, { message: "Trade name already exists", existing: trade }))).toEqual(trade);
  });

  it("isNullForAnythingElse", () => {
    expect(existingTrade(new ApiError(409, { message: "Trade code already exists" }))).toBeNull();
    expect(existingTrade(new ApiError(400, { existing: trade }))).toBeNull();
    expect(existingTrade(new Error("offline"))).toBeNull();
  });

  it("checksTheTaskFields", () => {
    expect(taskProblems(fields, true)).toEqual([]);
    expect(taskProblems({ ...fields, code: "9X", difficulty: "" }, true)).toEqual(["code", "difficulty"]);
    // The code is not sent when editing.
    expect(taskProblems({ ...fields, code: "" }, false)).toEqual([]);
  });

  it("sendsTheNosCodeBackAndTheRubricOnlyWhenGiven", () => {
    expect(taskRequest({ ...fields, nosCode: "ELE/Q0101" }, false)).toEqual({
      nameEn: "Fix a tap",
      nameHi: "नल ठीक करना",
      difficulty: 3,
      safetyCritical: false,
      nosCode: "ELE/Q0101",
    });
    const created = taskRequest(fields, true, '[{"id":"r1","textEn":"a","textHi":"अ"}]');
    expect(created).toEqual({
      code: "E2E_TASK_1",
      nameEn: "Fix a tap",
      nameHi: "नल ठीक करना",
      difficulty: 3,
      safetyCritical: false,
      nosCode: null,
      rubricJson: '[{"id":"r1","textEn":"a","textHi":"अ"}]',
    });
  });
});

describe("catalogueProblemsFrom", () => {
  it("namesTheFieldOrTheConflict", () => {
    expect(catalogueProblemsFrom(new ApiError(409, { message: "Trade code already exists" }))).toEqual(["codeTaken"]);
    expect(catalogueProblemsFrom(new ApiError(409, { message: "Task code already exists" }))).toEqual(["codeTaken"]);
    expect(catalogueProblemsFrom(new ApiError(409, { message: "Trade name already exists" }))).toEqual(["tradeExists"]);
    expect(
      catalogueProblemsFrom(new ApiError(400, { message: "rubricJson must be an array of {id, textEn, textHi}" })),
    ).toEqual(["rubricInvalid"]);
    expect(catalogueProblemsFrom(new ApiError(400, { fieldErrors: { nameHi: "must not be blank", code: "x" } }))).toEqual(
      ["nameHi", "code"],
    );
    expect(catalogueProblemsFrom(new ApiError(404, { message: "Task not found" }))).toEqual(["catalogueNotFound"]);
    expect(catalogueProblemsFrom(new TypeError("Failed to fetch"))).toEqual(["network"]);
  });
});
