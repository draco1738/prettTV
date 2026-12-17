package fi.jommi.rivi

/** Receives presentation-safe metadata only. Raw titles and click destinations live with Home. */
internal object HomeProgramRenderer {
    fun bind(card: PrettTvCard, p: Program?, discovery: Boolean, viewingHistoryMode: ViewingHistoryMode) {
        val presentation=p?.let(ProgramPresentation::from)
        card.title=p?.title ?: if(card.tag=="feature" && viewingHistoryMode==ViewingHistoryMode.THIS_TV_ONLY)"Your viewing on this TV" else if(discovery)"Find your next favorite" else "Make yourself at home"
        card.detail=when {
            card.isContinuationCard && presentation!=null -> presentation.source
            card.tag=="feature" && presentation!=null -> presentation.metadata
            else -> p?.detail ?: if(card.tag=="feature" && viewingHistoryMode==ViewingHistoryMode.THIS_TV_ONLY)"No local playback recorded yet" else if(discovery)"Browse your streaming apps" else "Your apps, one quiet place"
        }
        card.sourceLabel=presentation?.source.orEmpty()
        card.secondaryDetail=when {
            card.isContinuationCard -> presentation?.compactSelectedDetail.orEmpty()
            card.tag=="feature" -> presentation?.remaining.orEmpty()
            else -> presentation?.selectedDetail.orEmpty()
        }
        card.summary=p?.summary.orEmpty()
        card.action=if(p==null)"Browse apps" else if(presentation?.canResume==true)"Resume" else "Open ${p.app}"
        card.progress=if(p!=null && !p.catalog && p.position>0 && p.duration>p.position)p.progress else 0f
        card.stremio=p?.packageName=="com.stremio.one"
        card.contentDescription=(if(card.isContinuationCard)listOf(card.title,card.sourceLabel,card.secondaryDetail,card.action)
            else listOf(card.title,p?.detail ?: card.detail,card.action,card.sourceLabel)).filter(String::isNotBlank).distinct().joinToString(". ")
    }
}
