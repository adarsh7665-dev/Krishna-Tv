package tv.krishna
import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class KrishnaPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(KrishnaProvider())
    }
}
