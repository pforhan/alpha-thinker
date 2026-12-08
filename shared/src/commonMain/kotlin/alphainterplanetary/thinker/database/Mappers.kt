package alphainterplanetary.thinker.database

import alphainterplanetary.thinker.activitylog.LogEntry
import alphainterplanetary.thinker.activitylog.LogSource
import alphainterplanetary.thinker.activitylog.LogStep
import alphainterplanetary.thinker.activitylog.LogTopic
import alphainterplanetary.thinker.engine.config.EngineInstance
import alphainterplanetary.thinker.engine.config.EngineKind
import alphainterplanetary.thinker.engine.config.EngineRef
import alphainterplanetary.thinker.engine.config.EngineSelectionState
import alphainterplanetary.thinker.engine.config.RemoteProvider
import alphainterplanetary.thinker.engine.core.CachedPhaseSummary
import alphainterplanetary.thinker.engine.core.PhaseSummaryIntent
import alphainterplanetary.thinker.model.Answer
import alphainterplanetary.thinker.model.AnswerState
import alphainterplanetary.thinker.model.ExportArtifact
import alphainterplanetary.thinker.model.ExportConfig
import alphainterplanetary.thinker.model.ExportFormat
import alphainterplanetary.thinker.model.ExportStatus
import alphainterplanetary.thinker.model.Project
import alphainterplanetary.thinker.model.Question
import alphainterplanetary.thinker.model.Round
import alphainterplanetary.thinker.model.RoundOrigin
import alphainterplanetary.thinker.model.RoundOutcome
import alphainterplanetary.thinker.phases.Phase
import alphainterplanetary.thinker.util.randomUUID
import kotlin.time.Instant
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

fun Project.toEntity() = ProjectEntity(
  id = id,
  synopsis = synopsis,
  title = title,
  createdAt = createdAt.toEpochMilliseconds(),
  updatedAt = updatedAt.toEpochMilliseconds(),
  status = status,
  notes = notes,
  deletedAt = deletedAt?.toEpochMilliseconds(),
)

fun Question.toEntity(projectId: String, index: Int) = QuestionEntity(
  id = id,
  projectId = projectId,
  text = text,
  roundId = roundId,
  createdAt = timestamp.toEpochMilliseconds(),
  sortOrder = index,
  ignoredAt = ignoredAt?.toEpochMilliseconds(),
  answerState = answerState.name,
)

fun Answer.toEntity() = AnswerEntity(
  id = id,
  questionId = questionId,
  text = text,
  createdAt = createdAt.toEpochMilliseconds(),
)

fun Round.toEntity() = RoundEntity(
  id = id,
  projectId = projectId,
  phase = phase.key,
  roundNumber = roundNumber,
  origin = origin.name,
  startedAt = startedAt.toEpochMilliseconds(),
  completedAt = completedAt?.toEpochMilliseconds(),
  outcome = outcome.name,
  outcomeDetail = outcomeDetail,
)

fun LogEntry.toEntity(): LogEntryEntity = LogEntryEntity(
  id = id ?: 0,
  projectId = projectId,
  activityId = activityId,
  topic = topic.name,
  source = source?.name,
  step = step.name,
  log = log,
  timestampMillis = timestamp.toEpochMilliseconds(),
  raw = raw,
)

fun ProjectWithQuestions.toModel(
  answers: List<AnswerEntity>,
  rounds: List<RoundEntity>,
): Project =
  answers.groupBy { it.questionId }.let { answersByQuestionId ->
    Project(
      id = project.id,
      synopsis = project.synopsis,
      title = project.title,
      status = project.status,
      questions = questions
        .sortedBy { it.sortOrder }
        .map { question -> question.toModel(answersByQuestionId[question.id].orEmpty()) },
      rounds = rounds.map { it.toModel() },
      createdAt = Instant.fromEpochMilliseconds(project.createdAt),
      updatedAt = Instant.fromEpochMilliseconds(project.updatedAt),
      notes = project.notes,
      deletedAt = project.deletedAt?.let { Instant.fromEpochMilliseconds(it) },
    )
  }

fun QuestionEntity.toModel(answers: List<AnswerEntity>): Question = Question(
  id = id,
  text = text,
  timestamp = Instant.fromEpochMilliseconds(createdAt),
  roundId = roundId,
  ignoredAt = ignoredAt?.let { Instant.fromEpochMilliseconds(it) },
  answerState = AnswerState.fromStringOrNull(answerState) ?: AnswerState.Unanswered,
  answers = answers.map { it.toModel() }
)

fun AnswerEntity.toModel() = Answer(
  id = id,
  questionId = questionId,
  text = text,
  createdAt = Instant.fromEpochMilliseconds(createdAt)
)

fun RoundEntity.toModel() = Round(
  id = id,
  projectId = projectId,
  phase = requireNotNull(Phase.fromKey(phase)) { "Unknown phase key: $phase" },
  roundNumber = roundNumber,
  origin = RoundOrigin.valueOf(origin),
  startedAt = Instant.fromEpochMilliseconds(startedAt),
  completedAt = completedAt?.let { Instant.fromEpochMilliseconds(it) },
  outcome = RoundOutcome.valueOf(outcome),
  outcomeDetail = outcomeDetail,
)

fun LogEntryEntity.toModel(): LogEntry = LogEntry(
  id = id,
  projectId = projectId,
  activityId = activityId,
  topic = parseTopic(topic),
  source = source?.let(::parseSource),
  step = parseStep(step),
  log = log,
  timestamp = Instant.fromEpochMilliseconds(timestampMillis),
  raw = raw,
)

/** Unknown stored topics degrade to [LogTopic.Info] rather than crash. */
private fun parseTopic(name: String): LogTopic =
  runCatching { LogTopic.valueOf(name) }.getOrElse { LogTopic.Info }

private fun parseSource(name: String): LogSource? =
  runCatching { LogSource.valueOf(name) }.getOrNull()

private fun parseStep(name: String): LogStep =
  runCatching { LogStep.valueOf(name) }.getOrElse { LogStep.Note }

fun EngineInstance.toEntity() = EngineInstanceEntity(
  id = id,
  kind = kind.key,
  provider = provider?.key,
  label = label,
  baseUrl = baseUrl,
  apiKey = apiKey,
  model = model,
  contextTokens = contextTokens,
)

/**
 * A row whose kind no longer exists is dropped rather than crashed on: the
 * caller prunes it. See `EngineRepository.load`.
 */
fun EngineInstanceEntity.toModel(): EngineInstance? {
  val kind = EngineKind.fromKey(kind) ?: return null
  return EngineInstance(
    id = id,
    kind = kind,
    provider = provider?.let(RemoteProvider::fromKey),
    label = label,
    baseUrl = baseUrl,
    apiKey = apiKey,
    model = model,
    contextTokens = contextTokens,
  )
}

fun EngineSelectionState.toEntity() = EngineSelectionStateEntity(
  refKey = ref.storageKey,
  selected = selected,
  lastUsedAt = lastUsedAt,
)

fun EngineSelectionStateEntity.toModel() = EngineSelectionState(
  ref = EngineRef.fromStorageKey(refKey),
  selected = selected,
  lastUsedAt = lastUsedAt,
)

private val exportJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

fun ExportArtifact.toEntity(): ExportArtifactEntity = ExportArtifactEntity(
  id = id,
  projectId = projectId,
  createdAt = createdAt.toEpochMilliseconds(),
  filename = filename,
  format = format.name,
  configJson = exportJson.encodeToString(config),
  status = status.name,
  storageRef = storageRef,
  error = error,
  completedAt = completedAt?.toEpochMilliseconds(),
)

fun ExportArtifactEntity.toModel(): ExportArtifact = ExportArtifact(
  id = id,
  projectId = projectId,
  createdAt = Instant.fromEpochMilliseconds(createdAt),
  filename = filename,
  format = runCatching { ExportFormat.valueOf(format) }.getOrElse { ExportFormat.Markdown },
  config = runCatching { exportJson.decodeFromString<ExportConfig>(configJson) }
    .getOrElse { ExportConfig(outputName = filename.substringBeforeLast('.')) },
  status = runCatching { ExportStatus.valueOf(status) }.getOrElse { ExportStatus.Failed },
  storageRef = storageRef,
  error = error,
  completedAt = completedAt?.let { Instant.fromEpochMilliseconds(it) },
)

private val cacheJson = Json { ignoreUnknownKeys = true }
private val stringSetSerializer = ListSerializer(String.serializer())

fun CachedPhaseSummary.toEntity(id: String = randomUUID()): PhaseSummaryCacheEntity =
  PhaseSummaryCacheEntity(
    id = id,
    projectId = projectId,
    phaseKey = phaseKey,
    intent = intent.storageKey,
    engineIdentity = engineIdentity,
    inputFingerprint = inputFingerprint,
    coveredQuestionIdsJson = cacheJson.encodeToString(stringSetSerializer, coveredQuestionIds.toList()),
    summaryText = summaryText,
    createdAtEpochMs = createdAtEpochMs,
  )

fun PhaseSummaryCacheEntity.toModel(): CachedPhaseSummary? {
  val intent = PhaseSummaryIntent.fromStorageKey(intent) ?: return null
  val coveredIds = runCatching {
    cacheJson.decodeFromString(stringSetSerializer, coveredQuestionIdsJson).toSet()
  }.getOrElse { emptySet() }
  return CachedPhaseSummary(
    projectId = projectId,
    phaseKey = phaseKey,
    intent = intent,
    engineIdentity = engineIdentity,
    inputFingerprint = inputFingerprint,
    coveredQuestionIds = coveredIds,
    summaryText = summaryText,
    createdAtEpochMs = createdAtEpochMs,
  )
}
