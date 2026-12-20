package it.alby.clashplanner

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Risposte inventate, nello stesso formato di quelle reali. */
class OnlineTest {
    private val me = "#ME"
    private fun player(extra: String = "") =
        """{"tag":"#ME","trophies":10,"clan":{"tag":"#OURS","name":"Noi"},"leagueTier":{"id":105000033}$extra}"""
    private val inGroup = ""","currentLeagueGroupTag":"#G1","currentLeagueSeasonId":1796014800"""
    private val group = """{"members":[{"playerTag":"#A","leagueTrophies":800},{"playerTag":"#ME","leagueTrophies":700,"attackWinCount":10,"attackLoseCount":2},
        {"playerTag":"#B","leagueTrophies":700},{"playerTag":"#C","leagueTrophies":900}],"attackLogs":[],"defenseLogs":[]}"""

    private fun war(state: String, ours: String = "clan", tag: String = "#OURS", attacks: Int = 1, per: String = "\"attacksPerMember\":2,", member: String = me): String {
        val list = List(attacks) { """{"stars":3}""" }.joinToString()
        val us = """{"tag":"$tag","name":"Noi","stars":12,"members":[{"tag":"$member"${if (attacks > 0) ",\"attacks\":[$list]" else ""}}]}"""
        val them = """{"tag":"#THEM","name":"Loro","stars":9,"members":[]}"""
        val (clan, opponent) = if (ours == "clan") us to them else them to us
        return """{"state":"$state",$per"startTime":"20261206T210221.000Z","endTime":"20261207T210221.000Z","clan":$clan,"opponent":$opponent}"""
    }

    private fun fetch(vararg answers: Pair<String, Any>): OnlineState {
        val map = answers.toMap()
        return fetchOnline(me, 5) { path ->
            when (val a = map[path]) {
                null -> throw ApiException(404, "notFound")
                is ApiException -> throw a
                else -> JSONObject(a as String)
            }
        }
    }

    @Test fun `guerra normale con un attacco rimasto`() {
        val s = fetch("/players/%23ME" to player(), "/clans/%23OURS/currentwar" to war("inWar"))
        assertEquals(War(false, "inWar", "Loro", 12, 9, 1796590941, 1796677341, 1), s.war!!.copy(ours = emptyList()))
        assertEquals(1796677341 - WAR_NOTICE, s.war.noticeAt())
    }

    @Test fun `dettaglio della guerra`() {
        fun hit(by: String, on: String, stars: Int, percent: Int) = """{"attackerTag":"$by","defenderTag":"$on","stars":$stars,"destructionPercentage":$percent}"""
        fun member(tag: String, position: Int, hall: Int, vararg hits: String) = """{"tag":"$tag","name":"$tag","mapPosition":$position,"townhallLevel":$hall,"attacks":[${hits.joinToString()}]}"""
        // Membri in disordine e posizioni con salti, come nella lega tra clan.
        val us = listOf(
            member("#ME", 7, 17, hit("#ME", "#T2", 2, 80)),
            member("#U1", 2, 18, hit("#U1", "#T1", 1, 60), hit("#U1", "#T2", 2, 91)), member("#U3", 9, 16, hit("#U3", "#T4", 3, 100)),
        )
        val them = listOf(member("#T1", 1, 18), member("#T2", 3, 17), member("#T3", 4, 17), member("#T4", 8, 16, hit("#T4", "#U3", 3, 100)), member("#T5", 12, 15))
        val json = JSONObject("""{"state":"inWar","attacksPerMember":2,"startTime":"20261206T210221.000Z","endTime":"20261207T210221.000Z",
            "clan":{"tag":"#OURS","stars":6,"destructionPercentage":50.2,"members":$us},"opponent":{"tag":"#THEM","stars":3,"destructionPercentage":33.3,"members":$them}}""")
        val w = parseWar(json, "#OURS", me, false)!!
        assertEquals(listOf("#U1" to 0, "#ME" to 1, "#U3" to 1), w.ours.map { it.name to it.left })
        assertEquals(1, w.attacksLeft)
        assertEquals(9, w.theirLeft)
        assertEquals(listOf(Hit(2, 2, 80)), w.hits)
        assertEquals(Base(2, "#T2", 17, 2, 91, true), w.bases[1]) // vale l'attacco migliore, anche se non è mio
        // Prima le basi alla mia portata; poi quella già attaccata da me e quella con municipio più alto.
        assertEquals(listOf("#T3", "#T5", "#T1", "#T2"), w.targets().map { it.name })
        // Senza attacchi da fare non c'è nulla da consigliare: resta l'ordine della mappa.
        assertEquals(listOf("#T1", "#T2", "#T3", "#T5"), w.copy(ours = emptyList()).targets().map { it.name })
        assertEquals(w, warOf(JSONObject(w.toJson().toString())))
    }

    @Test fun `i dati salvati dalla versione precedente restano leggibili`() {
        val old = JSONObject("""{"league":false,"state":"inWar","opponent":"Loro","stars":1,"theirs":2,"start":3,"end":4,"left":1}""")
        assertEquals(War(false, "inWar", "Loro", 1, 2, 3, 4, 1), warOf(old))
    }

    @Test fun `nessun avviso se gli attacchi sono finiti o non partecipi`() {
        assertNull(parseWar(JSONObject(war("inWar", attacks = 2)), "#OURS", me, false)!!.noticeAt())
        val out = parseWar(JSONObject(war("inWar", member = "#X")), "#OURS", me, false)!!
        assertNull(out.attacksLeft)
        assertNull(out.noticeAt())
        assertNull(parseWar(JSONObject(war("warEnded")), "#OURS", me, false))
    }

    @Test fun `lega tra clan sceglie il turno in corso anche se siamo avversari`() {
        val s = fetch(
            "/players/%23ME" to player(), "/clans/%23OURS/currentwar" to """{"state":"notInWar","clan":{},"opponent":{}}""",
            "/clans/%23OURS/currentwar/leaguegroup" to """{"state":"inWar","rounds":[{"warTags":["#W0"]},{"warTags":["#W1","#W2"]},{"warTags":["#W3"]},{"warTags":["#0","#0"]}]}""",
            "/clanwarleagues/wars/%23W1" to war("inWar", tag = "#ALTRI", per = ""),
            "/clanwarleagues/wars/%23W2" to war("inWar", ours = "opponent", attacks = 0, per = ""),
            "/clanwarleagues/wars/%23W3" to war("preparation", attacks = 0, per = ""),
        )
        assertEquals(War(true, "inWar", "Loro", 12, 9, 1796590941, 1796677341, 1), s.war!!.copy(ours = emptyList()))
    }

    @Test fun `registro privato non blocca i trofei`() {
        val denied = ApiException(403, "accessDenied")
        val s = fetch("/players/%23ME" to player(), "/clans/%23OURS/currentwar" to denied, "/clans/%23OURS/currentwar/leaguegroup" to denied)
        assertTrue(s.warPrivate)
        assertNull(s.war)
        assertEquals(10, s.ranked.trophies)
    }

    @Test fun `la chiave rifiutata e un errore, non assenza di guerra`() {
        assertThrows(ApiException::class.java) {
            fetch("/players/%23ME" to ApiException(403, "accessDenied.invalidIp"))
        }
    }

    @Test fun `riconosce gli errori leggibili nella chiave`() {
        fun key(body: String) = "e30." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(body.toByteArray()) + ".firma"
        fun body(scope: String, ip: String) = """{"scopes":["$scope"],"limits":[{"tier":"developer/silver","type":"throttling"},{"cidrs":["$ip"],"type":"client"}]}"""
        val ip = Online.PROXY_IP
        assertNull(keyProblem(key(body("clash", ip)), ip))
        assertTrue("1.2.3.4" in keyProblem(key(body("clash", "1.2.3.4")), ip)!!)
        assertTrue("altro gioco" in keyProblem(key(body("royale", ip)), ip)!!)
        assertTrue("incompleta" in keyProblem("nome della chiave", ip)!!)
        assertTrue("incompleta" in keyProblem(key(body("clash", ip)).dropLast(6), ip)!!)
        assertEquals("a.b.c", cleanKey(" Bearer a.b\n .c \n"))
    }

    @Test fun `livelli dal nome inglese all'identificatore posseduto`() {
        val ids = apiIds(java.io.File("src/main/assets/api_names.json").readText())
        val p = JSONObject("""{"heroes":[{"name":"Barbarian King","level":111,"village":"home"}],"heroEquipment":[{"name":"Giant Gauntlet","level":9,"village":"home"}],
            "troops":[{"name":"Meteor Golem","level":3,"village":"home"},{"name":"Baby Dragon","level":20,"village":"builderBase"},{"name":"Novità","level":2,"village":"home"}]}""")
        val king = ids["Barbarian King"]!!.single()
        val gauntlet = ids["Giant Gauntlet"]!!.single()
        val dragon = ids["Baby Dragon"]!!.single()
        assertEquals(mapOf(king to 111, gauntlet to 9, 4000177 to 3), parseLevels(p, ids, setOf(king, gauntlet, dragon, 4000177)))
        assertEquals(mapOf(king to 111), parseLevels(p, ids, setOf(king, 4000167, 4000177))) // ambiguo: ignorato
    }

    @Test fun `battaglie e settimane dalla piu recente, senza quella in corso`() {
        fun battle(day: Int, trophies: Int) = """{"opponentName":"X","stars":2,"destructionPercentage":90,"trophies":$trophies,"creationTime":"2026-12-0${day}T10:00:00Z"}"""
        val full = """{"members":[{"playerTag":"#ME","leagueTrophies":51}],"attackLogs":[${battle(3, 11)},${battle(5, 40)}],"defenseLogs":[]}"""
        fun week(id: Long) = """{"leagueSeasonId":$id,"leagueTierId":105000033,"leagueTrophies":844,"placement":5,"attackWins":17,"attackLosses":1}"""
        val r = fetch(
            "/players/%23ME" to player(inGroup), "/leaguegroup/%23G1/1796014800?playerTag=%23ME" to full,
            "/players/%23ME/leaguehistory" to """{"items":[${week(1794805200)},${week(1796014800)},${week(1795410000)}]}""",
        ).ranked
        assertEquals(listOf(40, 11), r.attackLog.map { it.trophies })
        assertEquals(listOf(1795410000L, 1794805200L), r.history.map { it.season })
        assertEquals(18, r.history[0].attacks)
        assertEquals(r, rankedOf(JSONObject(r.toJson().toString())))
    }

    @Test fun `promemoria la domenica sera solo se restano attacchi`() {
        val rome = java.time.ZoneId.of("Europe/Rome")
        val r = Ranked(105000034, 700, 18, 3, 1797829200 - WEEK) // chiude lunedì 21 dicembre 2026 alle 06:00
        assertEquals(1797793200L, r.noticeAt(24, rome)) // domenica 20 alle 20:00
        // A New York la chiusura è a mezzanotte esatta di lunedì: vale ancora la sera prima, ora locale.
        assertEquals(1797814800L, r.noticeAt(24, java.time.ZoneId.of("America/New_York")))
        assertNull(r.noticeAt(18, rome))
        assertNull(r.noticeAt(0, rome))
        assertNull(r.copy(attacks = null).noticeAt(24, rome))
    }

    @Test fun `zone di promozione e retrocessione`() {
        val group = (100 downTo 1).map { it * 10 } // da 1000 a 10 trofei: salgono 15, scendono 15
        assertEquals(Zone(Place.UP, 15, 15, 10, null), zone(group, 860, 15, 15))
        assertEquals(Zone(Place.STAY, 15, 15, 11, 700), zone(group, 850, 15, 15))
        assertEquals(Zone(Place.STAY, 15, 15, 701, 10), zone(group, 160, 15, 15))
        assertEquals(Zone(Place.DOWN, 15, 15, 711, 11), zone(group, 150, 15, 15))
        assertNull(zone(group, 500, null, null))
        assertNull(zone(emptyList(), 0, 15, 15))
    }

    @Test fun `posizione e attacchi classificati`() {
        val s = fetch("/players/%23ME" to player(inGroup), "/leaguegroup/%23G1/1796014800?playerTag=%23ME" to group)
        assertEquals(listOf(105000033, 700, 12, 3), s.ranked.run { listOf(leagueId, trophies, attacks, rank) })
        assertEquals(listOf(900, 800, 700, 700), s.ranked.standings.map { it.trophies })
        assertEquals(2, s.ranked.standings.indexOfFirst { it.me })
        assertEquals(s.ranked, rankedOf(JSONObject(s.ranked.toJson().toString())))
        assertFalse(s.warPrivate)
        assertEquals(Ranked(105000033, 10, null, null), fetch("/players/%23ME" to player()).ranked)
    }
}
