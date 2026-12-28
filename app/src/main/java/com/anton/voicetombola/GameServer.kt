package com.anton.voicetombola

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

class GameServer(private val port: Int = 8889) {

    private var serverSocket: ServerSocket? = null
    private var running = false

    private val occupiedCards = mutableSetOf<Int>()
    private val playerSessions = mutableMapOf<String, Int>()
    private val cardOwners = mutableMapOf<Int, String>()
    private val drawnNumbers = mutableSetOf<Int>()

    fun start() {
        if (running) return
        running = true
        thread {
            try {
                serverSocket = ServerSocket(port)
                Log.d("GameServer", "Server started on port $port")
                while (running) {
                    val client = serverSocket?.accept() ?: break
                    handleClient(client)
                }
            } catch (e: Exception) {
                Log.e("GameServer", "Server error", e)
            }
        }
        startDiscoveryBroadcast()
    }

    private fun startDiscoveryBroadcast() {
        thread {
            try {
                val socket = DatagramSocket()
                socket.broadcast = true
                val data = "VOICETOMBOLA_CALLER_READY".toByteArray()
                val broadcastAddr = InetAddress.getByName("255.255.255.255")
                val packet = DatagramPacket(data, data.size, broadcastAddr, 8888)
                while (running) {
                    try {
                        socket.send(packet)
                    } catch (ignored: Exception) {}
                    Thread.sleep(1000)
                }
                socket.close()
            } catch (e: Exception) {
                Log.e("GameServer", "Broadcast error", e)
            }
        }
    }

    fun stop() {
        running = false
        serverSocket?.close()
        serverSocket = null
        synchronized(this) {
            occupiedCards.clear()
            playerSessions.clear()
            cardOwners.clear()
            drawnNumbers.clear()
        }
    }

    fun setDrawnNumbersDirect(numbers: List<Int>) {
        synchronized(this) {
            drawnNumbers.clear()
            drawnNumbers.addAll(numbers)
        }
    }

    fun getOnlineSummary(): String {
        synchronized(this) {
            return JSONObject()
                .put("players", playerSessions.size)
                .put("cards", occupiedCards.size)
                .toString()
        }
    }

    private fun handleClient(socket: Socket) {
        thread {
            try {
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val writer = PrintWriter(socket.getOutputStream(), true)
                val line = reader.readLine() ?: return@thread

                val response = processRequest(line)
                writer.println(response)

                socket.close()
            } catch (e: Exception) {
                Log.e("GameServer", "Client error", e)
            }
        }
    }

    private fun processRequest(request: String): String {
        return try {
            val json = JSONObject(request)
            val action = json.getString("action")
            val clientId = json.optString("clientId", "")

            synchronized(this) {
                if (clientId.isNotEmpty() && !playerSessions.containsKey(clientId)) {
                    if (playerSessions.size >= 6) {
                        return JSONObject()
                            .put("status", "error")
                            .put("message", "Maximum 6 online players allowed.")
                            .toString()
                    }
                    val usedNumbers = playerSessions.values.toSet()
                    var nextPlayerNum = 1
                    while (nextPlayerNum in usedNumbers) {
                        nextPlayerNum++
                    }
                    playerSessions[clientId] = nextPlayerNum
                }
            }

            when (action) {
                "getOccupied" -> {
                    synchronized(this) {
                        val responseJson = JSONObject()
                            .put("status", "ok")
                            .put("cards", JSONArray(occupiedCards))
                            .put("drawn", JSONArray(drawnNumbers))
                            .put("totalPlayers", playerSessions.size)
                        if (clientId.isNotEmpty() && playerSessions.containsKey(clientId)) {
                            responseJson.put("playerNum", playerSessions[clientId]!!)
                        }
                        responseJson.toString()
                    }
                }

                "setDrawn" -> {
                    val numbersArr = json.optJSONArray("numbers") ?: JSONArray()
                    synchronized(this) {
                        drawnNumbers.clear()
                        for (i in 0 until numbersArr.length()) {
                            drawnNumbers.add(numbersArr.getInt(i))
                        }
                        JSONObject()
                            .put("status", "ok")
                            .put("drawn", JSONArray(drawnNumbers))
                            .toString()
                    }
                }

                "getDrawn" -> {
                    synchronized(this) {
                        JSONObject()
                            .put("status", "ok")
                            .put("drawn", JSONArray(drawnNumbers))
                            .toString()
                    }
                }

                "claimCard" -> {
                    val cardId = json.getInt("cardId")
                    if (cardId < 1 || cardId > 72) {
                        return JSONObject().put("status", "error").put("message", "Invalid card ID").toString()
                    }
                    synchronized(this) {
                        val currentOwner = cardOwners[cardId]
                        if (currentOwner != null && currentOwner != clientId) {
                            return JSONObject()
                                .put("status", "error")
                                .put("message", "Card already taken")
                                .put("cardId", cardId)
                                .toString()
                        }
                        if (clientId.isNotEmpty()) cardOwners[cardId] = clientId
                        occupiedCards.add(cardId)
                        JSONObject()
                            .put("status", "ok")
                            .put("cardId", cardId)
                            .put("cards", JSONArray(occupiedCards))
                            .toString()
                    }
                }

                "releaseCard" -> {
                    val cardId = json.getInt("cardId")
                    synchronized(this) {
                        if (clientId.isNotEmpty()) {
                            val owner = cardOwners[cardId]
                            if (owner != null && owner != clientId) {
                                return JSONObject()
                                    .put("status", "error")
                                    .put("message", "Card is owned by another player")
                                    .put("cardId", cardId)
                                    .toString()
                            }
                        }
                        occupiedCards.remove(cardId)
                        cardOwners.remove(cardId)
                        JSONObject()
                            .put("status", "ok")
                            .put("cards", JSONArray(occupiedCards))
                            .toString()
                    }
                }

                "resetGame" -> {
                    synchronized(this) {
                        occupiedCards.clear()
                        playerSessions.clear()
                        cardOwners.clear()
                        drawnNumbers.clear()
                        JSONObject()
                            .put("status", "ok")
                            .put("cards", JSONArray(occupiedCards))
                            .toString()
                    }
                }

                else -> JSONObject()
                    .put("status", "error")
                    .put("message", "Unknown action")
                    .toString()
            }
        } catch (e: Exception) {
            JSONObject()
                .put("status", "error")
                .put("message", e.message ?: "Unknown error")
                .toString()
        }
    }
}

