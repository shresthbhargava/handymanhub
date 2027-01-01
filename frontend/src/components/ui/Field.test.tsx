// @vitest-environment jsdom
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { Field } from "./Field";

afterEach(cleanup);

const describedBy = (input: HTMLElement) =>
  (input.getAttribute("aria-describedby") ?? "")
    .split(" ")
    .filter(Boolean)
    .map((id) => document.getElementById(id)?.textContent);

describe("Field", () => {
  it("labelsItsInputAndPassesInputPropsThrough", () => {
    render(<Field label="PIN" name="pin" type="password" inputMode="numeric" maxLength={6} />);

    const input = screen.getByLabelText("PIN");
    expect(input.tagName).toBe("INPUT");
    expect(input.getAttribute("name")).toBe("pin");
    expect(input.getAttribute("type")).toBe("password");
    expect(input.getAttribute("inputmode")).toBe("numeric");
    expect(input.getAttribute("maxlength")).toBe("6");
    expect(input.getAttribute("aria-invalid")).toBeNull();
    expect(input.getAttribute("aria-describedby")).toBeNull();
  });

  it("linksTheHintAndTheErrorToTheInput", () => {
    render(<Field label="PIN" name="pin" hint="6 digits" error="Enter your PIN." />);

    const input = screen.getByLabelText("PIN");
    expect(describedBy(input)).toEqual(["6 digits", "Enter your PIN."]);
    expect(input.getAttribute("aria-invalid")).toBe("true");
  });

  it("givesEachFieldItsOwnIds", () => {
    render(
      <>
        <Field label="One" hint="first" />
        <Field label="Two" hint="second" />
      </>,
    );
    expect(describedBy(screen.getByLabelText("One"))).toEqual(["first"]);
    expect(describedBy(screen.getByLabelText("Two"))).toEqual(["second"]);
  });
});
