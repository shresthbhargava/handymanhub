"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useState, type ComponentType, type FormEvent, type SVGProps } from "react";
import { useCustomer, useLoad, type Customer } from "@/components/customer/CustomerScreen";
import { Loading } from "@/components/Loading";
import { Button, buttonClass } from "@/components/ui/Button";
import { Card } from "@/components/ui/Card";
import { Field } from "@/components/ui/Field";
import {
  CheckCircleIcon,
  HelmetIcon,
  HouseIcon,
  ListIcon,
  LockIcon,
  PencilIcon,
  SealIcon,
  SearchIcon,
  ToolboxIcon,
  WrenchIcon,
} from "@/components/ui/icons";
import { ROW, ROWS, NavRow, Screen, ScreenHead, Section, Title } from "@/components/ui/Screen";
import type { SkillDto } from "@/lib/api/customer";
import {
  HOME_TRADES,
  POPULAR_JOBS,
  findHref,
  readArea,
  skillIdFor,
  type Area,
  type HomeTradeKey,
} from "@/lib/customerHome";
import { useCustomerHomeMessages } from "./useCustomerHomeMessages";

type Icon = ComponentType<SVGProps<SVGSVGElement>>;

const TRADE_ICON: Record<HomeTradeKey, Icon> = {
  electrician: HelmetIcon,
  plumber: WrenchIcon,
  mason: HouseIcon,
  carpenter: ToolboxIcon,
  painter: PencilIcon,
};

const CHIP = "grid size-11 shrink-0 place-items-center rounded-md bg-ink/6 text-ink";

/** The signed-in customer's services home. */
export function CustomerHome() {
  const customer = useCustomer();
  return customer ? <HomeFor customer={customer} /> : <Loading />;
}

function HomeFor({ customer: { client } }: { customer: Customer }) {
  const { m } = useCustomerHomeMessages();
  const router = useRouter();
  // Only to turn trade names into the ids the find screen reads: the home shows without it.
  const loadSkills = useCallback(() => client.skills(), [client]);
  const [skills] = useLoad(loadSkills);
  const list: SkillDto[] | null = skills.state === "done" ? skills.data : null;
  const [typed, setTyped] = useState("");
  const [problem, setProblem] = useState<Extract<Area, { kind: "invalid" }>["problem"] | null>(null);

  // A PIN code or area already typed goes with a trade chosen below.
  const area = readArea(typed);
  const where =
    area.kind === "pincode" ? { pincode: area.pincode } : area.kind === "area" ? { area: area.area } : {};
  const hrefFor = (key: HomeTradeKey) => {
    const trade = HOME_TRADES.find((each) => each.key === key)!.skill;
    return findHref({ skillId: skillIdFor(list, trade), trade, ...where });
  };

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (area.kind === "invalid") return setProblem(area.problem);
    setProblem(null);
    router.push(findHref(where));
  }

  return (
    <Screen word="customer">
      <ScreenHead className="flex flex-wrap items-end justify-between gap-x-4 gap-y-3">
        <div className="min-w-0">
          <Title>{m.title}</Title>
          <p className="mt-1 text-muted">{m.lead}</p>
        </div>
        <Link href="/customer/bookings/" className={buttonClass("secondary")}>
          <ListIcon className="size-5 shrink-0" />
          {m.myBookings}
        </Link>
      </ScreenHead>

      <form onSubmit={submit} noValidate aria-label={m.search.title} className="grid gap-5 border-y border-line py-6">
        <Field
          label={m.search.label}
          hint={m.search.hint}
          autoComplete="postal-code"
          maxLength={60}
          value={typed}
          onChange={(event) => setTyped(event.target.value)}
          error={problem ? m.search[problem] : undefined}
        />
        <Button type="submit" variant="primary" className="justify-self-start">
          <SearchIcon className="size-5 shrink-0" />
          {m.search.submit}
        </Button>
      </form>

      <Section id="home-trades" title={m.trades.title}>
        <ul className="mt-4 grid gap-3 sm:grid-cols-2">
          {HOME_TRADES.map(({ key }) => (
            <TradeTile key={key} trade={key} href={hrefFor(key)} />
          ))}
        </ul>
      </Section>

      <Section id="home-jobs" title={m.jobs.title}>
        <ul className={`mt-4 ${ROWS}`}>
          {POPULAR_JOBS.map(({ key, trade }) => (
            <li key={key}>
              <NavRow href={hrefFor(trade)} Icon={TRADE_ICON[trade]}>
                {m.jobs[key]}
                <span className="block font-sans text-sm font-normal text-muted">{m.trades[trade].name}</span>
              </NavRow>
            </li>
          ))}
        </ul>
      </Section>

      <Section id="home-how" title={m.how.title}>
        <ol className={`mt-4 ${ROWS}`}>
          {(["choose", "see", "book", "pay"] as const).map((step, i) => (
            <li key={step} className={`${ROW} flex items-center gap-4`}>
              <span aria-hidden="true" className={`${CHIP} font-display text-lg font-bold`}>
                {i + 1}
              </span>
              <span className="min-w-0 flex-1">{m.how[step]}</span>
            </li>
          ))}
        </ol>
      </Section>

      <Section id="home-trust" title={m.trust.title}>
        <ul className={`mt-4 ${ROWS}`}>
          {(
            [
              ["mentors", SealIcon],
              ["noPhones", LockIcon],
              ["cash", CheckCircleIcon],
            ] as const
          ).map(([claim, ClaimIcon]) => (
            <li key={claim} className={`${ROW} flex items-center gap-4 font-semibold`}>
              <span className={`${CHIP} text-ok`}>
                <ClaimIcon className="size-6" />
              </span>
              <span className="min-w-0 flex-1">{m.trust[claim]}</span>
            </li>
          ))}
        </ul>
      </Section>
    </Screen>
  );
}

/** One trade: its icon, its name in both languages and what it covers; the whole card opens the find screen. */
function TradeTile({ trade, href }: { trade: HomeTradeKey; href: string }) {
  const { m, locale } = useCustomerHomeMessages();
  const { name, other, line } = m.trades[trade];
  const Icon = TRADE_ICON[trade];
  return (
    <Card as="li" className="group relative flex items-start gap-4 hover:border-ink/40">
      <span className={`${CHIP} group-hover:bg-accent group-hover:text-on-accent`}>
        <Icon className="size-6" />
      </span>
      <span className="grid min-w-0 flex-1 gap-0.5">
        <Link
          href={href}
          className="font-display text-lg leading-snug font-bold text-ink no-underline after:absolute after:inset-0 after:rounded-lg group-hover:underline group-hover:underline-offset-4"
        >
          {name}
        </Link>
        <span lang={locale === "hi" ? "en" : "hi"} className="text-sm font-semibold text-muted">
          {other}
        </span>
        <span className="text-muted">{line}</span>
      </span>
    </Card>
  );
}
