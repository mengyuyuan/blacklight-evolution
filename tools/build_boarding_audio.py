"""Render short original, mono in-game cues. Run separately from the suspension generator."""
from build_vehicle_load_audio import OUT, TAU, joint, noise, np, save, tail, time


def tear(t, onset, weight):
    dt = np.maximum(0, t - onset)
    air = noise(t, 920, 7900) * .17 + noise(t, 295, 1450) * .35
    shear = np.sin(TAU * (540 * dt + 820 * dt * dt)) * .16
    return (air + shear) * tail(t, onset, .011, .053) * weight


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    # The heavy lid lets go at the locking dog. The hinge stop is separately
    # triggered at its real contact tick, including a stronger timed pull.
    t = time(.31)
    snap = joint(t, .001, 79, 1.28) + joint(t, .023, 185, .69)
    snap += noise(t, 2350, 9000) * tail(t, .002, .0004, .012) * .51
    snap += .63 * np.sin(TAU * (46 * t - .69 * np.exp(-53 * t))) * tail(t, 0, .002, .071)
    save('turret_latch', snap + tear(t, .014, 1.25))

    # Lighter, spring-loaded canopy. A two-piece catch and a short scrape.
    t = time(.29)
    snap = joint(t, .001, 113, 1.03) + joint(t, .032, 201, .61)
    snap += .19 * np.sin(TAU * (967 * t - 1500 * t * t)) * tail(t, .025, .007, .061)
    save('canopy_latch', snap + tear(t, .021, .98))

    # One broad impact with a short metal ring and a quieter rebound.
    t = time(.41)
    stop = joint(t, .001, 64, 1.22) + joint(t, .058, 159, .36)
    stop += .26 * noise(t, 82, 640) * tail(t, 0, .0017, .083)
    for hz, strength in ((154, .43), (323, .28), (635, .17), (1261, .068), (2370, .048)):
        stop += strength * np.sin(TAU * hz * t) * tail(t, .001, .002, .095)
    save('hinge_stop', stop)

    # The handle pulls up against locking dogs twice. The latch and stop
    # remain separate events, on both automatic and button-assisted actions.
    t = time(.205)
    drag = .43 * noise(t, 148, 1450) * tail(t, 0, .003, .035)
    drag += .26 * np.sin(TAU * (191*t + 850*t*t)) * tail(t, 0, .004, .058)
    drag += .42 * np.sin(TAU * (68*t + 184*t*t)) * tail(t, 0, .0024, .057)
    drag += joint(t, .009, 135, .68) + joint(t, .068, 73, .63)
    save('turret_strain', drag)

    t = time(.33)
    lid = joint(t, .002, 71, 1.25) + joint(t, .044, 206, .42)
    lid += np.sin(TAU*43*t)*tail(t, .001, .002, .087)*.52
    lid += noise(t, 140, 1740)*tail(t, .003, .002, .033)*.47
    save('turret_close', lid)

    # A damped compression, tearing fibres and a downward intake heard
    # through steel. All layers are procedural. No dry exterior kill cue.
    t = time(.537)
    wet = noise(t, 100, 490)
    rasp = noise(t, 410, 1300)
    rumble = np.sin(TAU * (53*t - .98*np.exp(-35*t)))
    mix = (rumble*.83 + .45*wet)*tail(t, 0, .005, .112)
    for at, hz, amount in ((.012, 221, 1.0), (.053, 176, .67), (.094, 144, .82), (.201, 112, .73)):
        dt = np.maximum(0, t-at)
        grip = np.sin(TAU * hz * (dt*.38 + .018*(1-np.exp(-31*dt))))
        mix += amount * (grip + .4*wet + .16*rasp) * tail(t, at, .002, .027)
    intake = noise(t, 162, 685) * (.73 + .27*np.sin(TAU*(20*t+17*t*t)))
    mix += .52 * intake * tail(t, .051, .05, .145)
    mix += (.87*rumble+.25*wet) * tail(t,.208,.006,.086)
    mix += .26 * np.sin(TAU*93*t) * tail(t,.22,.002,.096)
    save('turret_inside', mix)

    # Compress the boot sole and then excite the metal panel under it.
    t = time(.213)
    sole = noise(t, 245, 1830) * tail(t, .002, .0025, .025) * .38
    heel = np.sin(TAU * (75*t - .28*np.exp(-83*t))) * tail(t, .004, .002, .051)
    spring = joint(t, .015, 126, .62) + .15 * joint(t, .065, 202, .72)
    save('boarding_plant', sole + .86*heel + spring)

    # Rising stress before the third pull. Leave room for the separate latch transient.
    t = time(.25)
    build = np.sin(np.pi * t / .25)**.72 * (.13 + 3*t)
    low = .68*np.sin(TAU * (61*t + 93*t*t))
    squeal = .33*np.sin(TAU * (248*t + 358*t*t + .039*np.sin(TAU*27*t)))
    scrape = noise(t, 326, 1890) * (.17 + .12*np.sin(TAU*(18*t + 17*t*t)))
    stress = (low + squeal + scrape) * build
    for at, hz in ((.014, 103), (.093, 139), (.171, 171)):
        stress += joint(t, at, hz, .37)
    save('turret_load', stress)


if __name__ == '__main__':
    main()
