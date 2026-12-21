# Music analysis check

Clips compared: 24
- Mel (Kotlin vs Essentia): worst max abs diff 0.0012, median 0.0003
- Heads (phone pipeline vs reference): worst 0.4624, median 0.0503
- Top style same as reference: 9/24; top-3 overlap 0.57
- Jamendo instrument tag in phone's top 3: 0/0
- Jamendo genre tag in phone's top 3: 0/0
- Key (phone DSP vs Essentia bgate, confident only): exact 7/22, exact or related 13/22 (Essentia temperley vs bgate exact: 13/22)
- Tempo (phone vs Essentia multifeature, confident only): within 4% 7/8, incl. half/double 8/8

## YAMNet family scores (mean over the clip) for Jamendo clips tagged with that family vs not

| family | tagged: p25 / median / p75 (n) | untagged: median / p90 (n) |
|---|---|---|
| vocals | - / - / - (0) | - / - (0) |
| guitar | - / - / - (0) | - / - (0) |
| drums | - / - / - (0) | - / - (0) |
| keys | - / - / - (0) | - / - (0) |
| synth | - / - / - (0) | - / - (0) |
| strings | - / - / - (0) | - / - (0) |
| brass | - / - / - (0) | - / - (0) |
| woodwinds | - / - / - (0) | - / - (0) |
| bass | - / - / - (0) | - / - (0) |

## Per clip (phone / reference)

| id | name | styles (phone) | styles (ref) | instruments | genres | key | bpm | sound kind | YAMNet | tags |
|---|---|---|---|---|---|---|---|---|---|---|
| r0_galgalatz | Galgalatz /  | African, Alternative Rock, Trip Hop | Big Beat, Indie Rock, Trip Hop | bass, drums, electricguitar | electronic, pop | Bm / Em | 117 / 118 | MUSIC | Music 0.95, Pop music 0.02, Rock music 0.02, Grunge 0.02 | music,hits,traffic |
| r0_kan_bet | Kan Bet (Reshet Bet) /  | J-pop, Ballad, Boom Bap | Boom Bap, J-pop, Ballad | synthesizer, drums, bass | pop, hiphop | Eb / Eb | 107 / 152 | TALK_OVER_MUSIC | Speech 0.77, Music 0.57, Speech synthesizer 0.02, Spray 0.01 | news,talk,current affairs |
| r0_kan_gimel | Kan Gimel (Reshet Gimel) /  | Ballad, Folk, Opera | Folk, Ballad, Opera | drums, guitar, bass | pop, poprock | Eb / Eb | 96 / 96 | MUSIC | Music 0.93, Pop music 0.02, Rhythm and blues 0.01, Singing 0.01 | israeli music,music |
| r0_galatz | Galei Tzahal (Army Radio) /  | Horrorcore, Hardcore Hip-Hop, Religious | Horrorcore, Hardcore Hip-Hop, Conscious | synthesizer, bass, drums | hiphop, rap | B / Eb | 89 / 109 | TALK_OVER_MUSIC | Speech 0.54, Music 0.45, Speech synthesizer 0.01, Pop music 0.01 | news,talk,music |
| r0_fm103 | 103FM /  | Audiobook, Folk, Comedy | Punk, Alternative Rock, DJ Battle Tool | electricguitar, drums, bass | hiphop, electronic | B / Ebm | 100 / 74 | TALK_OVER_MUSIC | Speech 0.80, Music 0.21, Speech synthesizer 0.04, Heart sounds, heartbeat 0.01 | news,talk |
| r0_fm102 | Radio Tel Aviv 102FM /  | Parody, Alternative Rock, Experimental | Electro House, Punk, Alternative Rock | bass, drums, synthesizer | pop, electronic | G / C | 123 / 121 | TALK_OVER_MUSIC | Music 0.67, Speech 0.59, Glockenspiel 0.01, Mallet percussion 0.01 | pop,talk |
| r0_eco99 | Eco 99FM /  | Alternative Rock, DJ Battle Tool, Punk | Alternative Rock, Punk, DJ Battle Tool | synthesizer, drums, bass | pop, rock | C / C | 100 / 113 | TALK_OVER_MUSIC | Speech 0.60, Music 0.46, Pop music 0.01, Jingle (music) 0.00 | pop,music |
| r0_fm100 | Radius 100FM / CDN - Powered By Multix Technolog | Pop Rock, Power Pop, New Wave | Pop Rock, New Wave, AOR | guitar, electricguitar, acousticguitar | pop, folk | D / D | 114 / 113 | MUSIC | Music 0.85, Christian music 0.04, Singing 0.04, Pop music 0.04 | pop,hits |
| r0_kan_88 | Kan 88 /  | Ragtime, Boogie Woogie, Folk | Spoken Word, Piano Blues, Poetry | piano, acousticguitar, guitar | pop, popfolk | Em / G | 129 / 130 | MUSIC | Music 0.61, Speech 0.25, Piano 0.02, Keyboard (musical) 0.01 | music,rock,jazz |
| r0_kan_tarbut | Kan Tarbut /  | Religious, Comedy, Delta Blues | Comedy, Dialogue, Spoken Word | synthesizer, bass, electricguitar | electronic, hiphop | Em / Am | 106 / 161 | TALK | Speech 0.93, Speech synthesizer 0.05, Radio 0.03, Telephone 0.01 | culture,talk |
| r0_kan_moreshet | Kan Moreshet /  | Comedy, Dialogue, Story | Dialogue, Comedy, Story | synthesizer, electricguitar, drums | electronic, pop | - / F# | 99 / 129 | TALK | Speech 0.84, Duck 0.03, Fowl 0.02, Radio 0.02 | religious,jewish |
| r0_kan_reka | Kan REKA /  | Dialogue, Religious, Audiobook | Audiobook, Spoken Word, Experimental | synthesizer, electricguitar, bass | hiphop, electronic | Bm / Cm | 104 / 104 | TALK | Speech 0.79, Music 0.10, Speech synthesizer 0.02, Radio 0.01 | multilingual,immigrants |
| r1_galgalatz | Galgalatz /  | Yé-Yé, Chanson, Pop Rock | Yé-Yé, Pop Rock, Chanson | drums, bass, piano | pop, folk | G / C | 91 / 92 | MUSIC | Music 0.87, Singing 0.03, Music of Asia 0.02, Pop music 0.02 | music,hits,traffic |
| r1_kan_bet | Kan Bet (Reshet Bet) /  | Punk, Turntablism, Interview | Audiobook, Punk, Turntablism | synthesizer, electricguitar, bass | rock, electronic | Em / Bbm | 117 / 117 | TALK | Speech 0.92, Speech synthesizer 0.03, Narration, monologue 0.01, Radio 0.01 | news,talk,current affairs |
| r1_kan_gimel | Kan Gimel (Reshet Gimel) /  | Comedy, Spoken Word, Dialogue | Comedy, Dialogue, Spoken Word | synthesizer, electricguitar, bass | rock, pop | Bm / Bbm | 113 / 95 | TALK | Speech 0.83, Speech synthesizer 0.02, Chant 0.01, Mantra 0.01 | israeli music,music |
| r1_galatz | Galei Tzahal (Army Radio) /  | Hardcore Hip-Hop, Country Blues, Gangsta | Trap, Hardcore Hip-Hop, Boom Bap | electricguitar, bass, voice | hiphop, rap | Bm / Bb | 102 / 126 | TALK | Speech 0.97, Speech synthesizer 0.10, Narration, monologue 0.01, Radio 0.00 | news,talk,music |
| r1_fm103 | 103FM /  | Audiobook, Punk, Comedy | Audiobook, Comedy, Dialogue | synthesizer, electricguitar, drums | electronic, hiphop | Ebm / Bb | 81 / 111 | TALK | Speech 0.90, Radio 0.03, Speech synthesizer 0.03, Telephone 0.01 | news,talk |
| r1_fm102 | Radio Tel Aviv 102FM /  | Pop Rock, Ballad, Experimental | Soukous, Pop Rock, African | synthesizer, electricguitar, guitar | pop, electronic | D / D | 114 / 113 | MUSIC | Music 0.88, Christian music 0.02, Christmas music 0.02, Singing 0.01 | pop,talk |
| r1_eco99 | Eco 99FM /  | Alternative Rock, Punk, Pop Rock | Comedy, Education, Monolog | synthesizer, electricguitar, drums | pop, rock | C / C | 98 / 144 | TALK_OVER_MUSIC | Speech 0.77, Music 0.31, Radio 0.02, Speech synthesizer 0.01 | pop,music |
| r1_fm100 | Radius 100FM / CDN - Powered By Multix Technolog | Dance-pop, Ballad, K-pop | Tropical House, Dance-pop, Reggaeton | drums, guitar, electricguitar | pop, electronic | F# / F# | 99 / 99 | MUSIC | Music 0.92, Pop music 0.03, Music of Asia 0.02, Singing 0.02 | pop,hits |
| r1_kan_88 | Kan 88 /  | Alternative Rock, Pop Rock, Vocal | Alternative Rock, Pop Rock, Brit Pop | drums, bass, piano | pop, rock | C / D | 82 / 163 | MUSIC | Music 0.89, Christmas music 0.03, Christian music 0.02, Singing 0.02 | music,rock,jazz |
| r1_kan_tarbut | Kan Tarbut /  | Radioplay, Spoken Word, Dialogue | Comedy, Dialogue, Spoken Word | bass, synthesizer, drums | hiphop, rap | Em / Dm | 117 / 136 | TALK | Speech 0.82, Outside, rural or natural 0.02, Outside, urban or manmade 0.01, Vehicle 0.01 | culture,talk |
| r1_kan_moreshet | Kan Moreshet /  | Spoken Word, Audiobook, Poetry | Spoken Word, Audiobook, Poetry | synthesizer, electricguitar, bass | electronic, rock | Em / C#m | 96 / 88 | TALK | Speech 0.91, Speech synthesizer 0.04, Radio 0.02, Narration, monologue 0.01 | religious,jewish |
| r1_kan_reka | Kan REKA /  | Story, Poetry, Comedy | Story, Spoken Word, Education | synthesizer, electricguitar, bass | electronic, experimental | Em / Am | 83 / 85 | TALK | Speech 0.95, Speech synthesizer 0.04, Radio 0.01, Narration, monologue 0.01 | multilingual,immigrants |
